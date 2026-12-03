package app.mibajador;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.Toast;

import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import kotlin.Unit;
import kotlin.jvm.functions.Function3;

public class DescargaService extends Service {

    static final String TAG = "BajarVideos";
    static final String CANAL = "descargas";
    static final String EXTRA_URL = "url";
    static final String EXTRA_ACTUALIZAR = "actualizar";
    static final int ID_PROGRESO = 1;
    static final long UN_DIA = 24L * 60L * 60L * 1000L;
    static final ExecutorService COLA = Executors.newSingleThreadExecutor();
    static boolean motorListo = false;

    NotificationManager nm;
    final Handler principal = new Handler(Looper.getMainLooper());
    int ultimoPorcentaje = -2;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(
                new NotificationChannel(CANAL, "Descargas", NotificationManager.IMPORTANCE_LOW));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        final String url = intent == null ? null : intent.getStringExtra(EXTRA_URL);
        final boolean actualizar = intent != null && intent.getBooleanExtra(EXTRA_ACTUALIZAR, false);

        startForeground(ID_PROGRESO, notificacion("Preparando...", 0, true),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);

        COLA.execute(() -> {
            try {
                if (actualizar) {
                    actualizarMotor();
                } else if (url != null) {
                    descargar(url);
                }
            } finally {
                stopSelf(startId);
            }
        });
        return START_NOT_STICKY;
    }

    Notification notificacion(String texto, int progreso, boolean indeterminado) {
        return new Notification.Builder(this, CANAL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Bajar Videos")
                .setContentText(texto)
                .setOngoing(true)
                .setProgress(100, progreso, indeterminado)
                .build();
    }

    void mostrarProgreso(String texto, int progreso, boolean indeterminado) {
        nm.notify(ID_PROGRESO, notificacion(texto, progreso, indeterminado));
    }

    void avisarFinal(String titulo, String texto) {
        Notification n = new Notification.Builder(this, CANAL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(titulo)
                .setContentText(texto)
                .setAutoCancel(true)
                .build();
        nm.notify((int) (System.currentTimeMillis() % 100000L) + 100, n);
    }

    void avisar(String mensaje) {
        principal.post(() -> Toast.makeText(getApplicationContext(), mensaje, Toast.LENGTH_LONG).show());
    }

    static synchronized void iniciarMotor(Context contexto) throws Exception {
        if (motorListo) {
            return;
        }
        YoutubeDL.getInstance().init(contexto);
        try {
            Class<?> clase = Class.forName("com.yausername.ffmpeg.FFmpeg");
            Object instancia = clase.getMethod("getInstance").invoke(null);
            clase.getMethod("init", Context.class).invoke(instancia, contexto);
        } catch (Exception e) {
            Log.e(TAG, "no se pudo iniciar ffmpeg", e);
        }
        motorListo = true;
    }

    void actualizarSiHaceFalta() {
        SharedPreferences prefs = getSharedPreferences("motor", MODE_PRIVATE);
        long ahora = System.currentTimeMillis();
        if (ahora - prefs.getLong("ultima", 0L) < UN_DIA) {
            return;
        }
        try {
            mostrarProgreso("Actualizando motor...", 0, true);
            YoutubeDL.getInstance().updateYoutubeDL(getApplicationContext(), YoutubeDL.UpdateChannel._STABLE);
            prefs.edit().putLong("ultima", ahora).apply();
        } catch (Exception e) {
            Log.e(TAG, "no se pudo actualizar", e);
        }
    }

    void actualizarMotor() {
        try {
            mostrarProgreso("Actualizando motor...", 0, true);
            iniciarMotor(getApplicationContext());
            YoutubeDL.getInstance().updateYoutubeDL(getApplicationContext(), YoutubeDL.UpdateChannel._STABLE);
            getSharedPreferences("motor", MODE_PRIVATE).edit()
                    .putLong("ultima", System.currentTimeMillis()).apply();
            avisar("Motor actualizado: " + YoutubeDL.getInstance().versionName(getApplicationContext()));
        } catch (Exception e) {
            Log.e(TAG, "fallo al actualizar", e);
            avisar("No se pudo actualizar: " + recortar(e.getMessage()));
        }
    }

    void descargar(String url) {
        File carpeta = new File(getCacheDir(), "dl_" + System.currentTimeMillis());
        carpeta.mkdirs();
        ultimoPorcentaje = -2;
        try {
            mostrarProgreso("Preparando motor...", 0, true);
            iniciarMotor(getApplicationContext());
            actualizarSiHaceFalta();

            YoutubeDLRequest request = new YoutubeDLRequest(url);
            request.addOption("--no-playlist");
            request.addOption("--no-mtime");
            request.addOption("-f", "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/b");
            request.addOption("--merge-output-format", "mp4");
            request.addOption("-o", carpeta.getAbsolutePath() + "/%(title).80s.%(ext)s");

            Function3<Float, Long, String, Unit> progreso = new Function3<Float, Long, String, Unit>() {
                @Override
                public Unit invoke(Float porcentaje, Long eta, String linea) {
                    int p = (int) porcentaje.floatValue();
                    if (p != ultimoPorcentaje) {
                        ultimoPorcentaje = p;
                        mostrarProgreso("Descargando " + Math.max(p, 0) + "%", Math.max(p, 0), p < 0);
                    }
                    return Unit.INSTANCE;
                }
            };

            mostrarProgreso("Descargando...", 0, true);
            YoutubeDL.getInstance().execute(request, "bajar_" + System.currentTimeMillis(), progreso);

            int guardados = 0;
            String nombreGuardado = "";
            File[] archivos = carpeta.listFiles();
            if (archivos != null) {
                for (File f : archivos) {
                    if (guardarEnGaleria(f)) {
                        guardados++;
                        nombreGuardado = f.getName();
                    }
                }
            }
            if (guardados > 0) {
                avisarFinal("Listo", nombreGuardado + " (Descargas)");
                avisar("Listo: " + nombreGuardado);
            } else {
                avisarFinal("No se pudo guardar", "No se encontro el archivo descargado");
                avisar("No se encontro el archivo descargado");
            }
        } catch (Exception e) {
            Log.e(TAG, "fallo la descarga", e);
            avisarFinal("No se pudo descargar", recortar(e.getMessage()));
            avisar("No se pudo descargar: " + recortar(e.getMessage()));
        } finally {
            borrar(carpeta);
        }
    }

    boolean guardarEnGaleria(File archivo) {
        String nombre = archivo.getName();
        String mime = tipoMime(nombre);
        Uri coleccion;
        String ruta;
        if (mime.startsWith("video/")) {
            coleccion = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
            ruta = Environment.DIRECTORY_MOVIES + "/Descargas";
        } else if (mime.startsWith("image/")) {
            coleccion = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            ruta = Environment.DIRECTORY_PICTURES + "/Descargas";
        } else if (mime.startsWith("audio/")) {
            coleccion = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
            ruta = Environment.DIRECTORY_MUSIC + "/Descargas";
        } else {
            return false;
        }

        ContentValues valores = new ContentValues();
        valores.put(MediaStore.MediaColumns.DISPLAY_NAME, nombre);
        valores.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        valores.put(MediaStore.MediaColumns.RELATIVE_PATH, ruta);
        valores.put(MediaStore.MediaColumns.IS_PENDING, 1);

        ContentResolver resolver = getContentResolver();
        Uri destino = resolver.insert(coleccion, valores);
        if (destino == null) {
            return false;
        }
        try (InputStream entrada = new FileInputStream(archivo);
             OutputStream salida = resolver.openOutputStream(destino)) {
            if (salida == null) {
                resolver.delete(destino, null, null);
                return false;
            }
            byte[] buffer = new byte[65536];
            int leidos;
            while ((leidos = entrada.read(buffer)) > 0) {
                salida.write(buffer, 0, leidos);
            }
        } catch (Exception e) {
            Log.e(TAG, "no se pudo copiar", e);
            resolver.delete(destino, null, null);
            return false;
        }
        valores.clear();
        valores.put(MediaStore.MediaColumns.IS_PENDING, 0);
        resolver.update(destino, valores, null, null);
        return true;
    }

    static String tipoMime(String nombre) {
        String n = nombre.toLowerCase(Locale.ROOT);
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".webm")) return "video/webm";
        if (n.endsWith(".mkv")) return "video/x-matroska";
        if (n.endsWith(".mov")) return "video/quicktime";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".m4a")) return "audio/mp4";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        return "application/octet-stream";
    }

    static String recortar(String texto) {
        if (texto == null) {
            return "error desconocido";
        }
        String limpio = texto.replace('\n', ' ').trim();
        return limpio.length() > 200 ? limpio.substring(0, 200) : limpio;
    }

    static void borrar(File f) {
        File[] hijos = f.listFiles();
        if (hijos != null) {
            for (File h : hijos) {
                borrar(h);
            }
        }
        f.delete();
    }
}
