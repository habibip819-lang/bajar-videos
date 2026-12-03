package app.mibajador;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {

    static final String PERMISO = "com.termux.permission.RUN_COMMAND";
    static final int CODIGO = 1;
    static final String SCRIPT = "/data/data/com.termux/files/home/bin/termux-url-opener";
    static final String CASA = "/data/data/com.termux/files/home";

    String enlacePendiente = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Intent intent = getIntent();
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            String texto = intent.getStringExtra(Intent.EXTRA_TEXT);
            String enlace = sacarEnlace(texto);
            if (enlace == null) {
                avisar("No encontre un enlace en lo que compartiste");
                finish();
                return;
            }
            if (checkSelfPermission(PERMISO) == PackageManager.PERMISSION_GRANTED) {
                enviarATermux(enlace);
                finish();
            } else {
                enlacePendiente = enlace;
                requestPermissions(new String[]{PERMISO}, CODIGO);
            }
            return;
        }

        mostrarInicio();
    }

    static String sacarEnlace(String texto) {
        if (texto == null) {
            return null;
        }
        Matcher m = Pattern.compile("https?://\\S+").matcher(texto);
        if (m.find()) {
            return m.group();
        }
        return null;
    }

    void enviarATermux(String enlace) {
        try {
            Intent i = new Intent("com.termux.RUN_COMMAND");
            i.setClassName("com.termux", "com.termux.app.RunCommandService");
            i.putExtra("com.termux.RUN_COMMAND_PATH", SCRIPT);
            i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", new String[]{enlace});
            i.putExtra("com.termux.RUN_COMMAND_WORKDIR", CASA);
            i.putExtra("com.termux.RUN_COMMAND_BACKGROUND", false);
            i.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0");
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(i);
            } else {
                startService(i);
            }
            avisar("Descargando...");
        } catch (Exception e) {
            avisar("Error: " + e.getMessage());
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean dado = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (enlacePendiente != null) {
            if (dado) {
                enviarATermux(enlacePendiente);
            } else {
                avisar("Falta el permiso de Termux. Abre la app Bajar Videos para darlo");
            }
            finish();
        } else if (dado) {
            avisar("Permiso listo");
        } else {
            avisar("Permiso no dado");
        }
    }

    void mostrarInicio() {
        LinearLayout caja = new LinearLayout(this);
        caja.setOrientation(LinearLayout.VERTICAL);
        caja.setBackgroundColor(Color.WHITE);
        caja.setPadding(48, 96, 48, 48);

        TextView texto = new TextView(this);
        texto.setTextColor(Color.BLACK);
        texto.setTextSize(18);
        texto.setText("Bajar Videos\n\n"
                + "1. Toca el boton para dar el permiso de Termux.\n"
                + "2. En YouTube, Pinterest o TikTok toca Compartir y elige Bajar Videos.\n"
                + "3. El video queda en Movies/Descargas.");
        caja.addView(texto);

        Button boton = new Button(this);
        boton.setText("Dar permiso de Termux");
        boton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestPermissions(new String[]{PERMISO}, CODIGO);
            }
        });
        caja.addView(boton);

        setContentView(caja);
    }

    void avisar(String mensaje) {
        Toast.makeText(this, mensaje, Toast.LENGTH_LONG).show();
    }
}
