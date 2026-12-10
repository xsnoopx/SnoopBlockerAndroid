package com.xsnoopx.snoopblocker;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.system.OsConstants;
import android.util.Log;
import android.view.View;
import android.widget.RemoteViews;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.IDN;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.StandardProtocolFamily;
import java.nio.channels.DatagramChannel;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public class BlockerVpnService extends VpnService {

    private static final String TAG = "SnoopBlocker";
    public static final String ACTION_START = "com.xsnoopx.snoopblocker.START";
    public static final String ACTION_STOP = "com.xsnoopx.snoopblocker.STOP";
    public static final String ACTION_REFRESH_NOTIFICATION = "com.xsnoopx.snoopblocker.REFRESH_NOTIFICATION";
    /** Recalcula o DNS de encaminhamento sem reiniciar o tunel. */
    public static final String ACTION_REFRESH_UPSTREAM = "com.xsnoopx.snoopblocker.REFRESH_UPSTREAM";
    /** Reinicia a VPN no proprio servico, sem parar e religar por fora. */
    public static final String ACTION_RESTART = "com.xsnoopx.snoopblocker.RESTART";
    public static final String PREFS_NAME = "snoop_blocker";
    public static final String KEY_NOTIF_SILENT = "notif_silent";
    public static final String KEY_WHITELIST = "whitelist";
    public static final String KEY_CUSTOM_BLOCKS = "custom_blocks";
    /** Apps que passam pela VPN (lista de inclusao). */
    public static final String KEY_APPS = "vpn_apps";
    /** Apps liberados da VPN: o DNS deles nao passa pelo bloqueador. */
    public static final String KEY_APPS_EXEMPT = "vpn_apps_exempt";
    public static final String KEY_AUTO_START = "auto_start";
    /** Ligado: consultas liberadas vao primeiro ao resolvedor publico de filtragem. */
    public static final String KEY_REINFORCED_DNS = "reinforced_dns";
    public static final String EXTRA_KEEP_AUTO_START = "keep_auto_start";
    public static final String EXTRA_FROM_BOOT = "from_boot";
    public static final String CHANNEL_ID = "snoop_blocker_vpn";
    /** Canal do aviso normal (importancia baixa). */
    public static final String CHANNEL_NORMAL_ID = "snoop_blocker_vpn_normal";
    /** Canal do aviso silencioso (importancia minima, sem som e sem icone na barra). */
    public static final String CHANNEL_SILENT_ID = "snoop_blocker_vpn_silent";
    public static final String CHANNEL_SHORTCUT_ID = "snoop_blocker_shortcut";
    private static final int NOTIFICATION_ID = 41;
    public static final int SHORTCUT_NOTIFICATION_ID = 42;
    private static final int MAX_HISTORY = 100;
    private static final long UPSTREAM_FAILURE_BACKOFF_MS = 30000;
    /** Tempo de espera do servidor DNS preferido e dos reservas. */
    private static final int UPSTREAM_TIMEOUT_MS = 1500;
    private static final int UPSTREAM_FALLBACK_TIMEOUT_MS = 1200;
    private static final String[] FALLBACK_DNS_V4 = {"1.1.1.1", "8.8.8.8"};
    private static final String[] FALLBACK_DNS_V6 = {
        "2606:4700:4700::1111", "2001:4860:4860::8888"
    };
    // Resolvedor publico de filtragem acessado por IP: o nome do
    // provedor pode estar na lista anti-DoH e nao pode ser necessario aqui.
    private static final String[] REINFORCED_DNS_V4 = {"94.140.14.14", "94.140.15.15"};
    private static final String[] REINFORCED_DNS_V6 = {
        "2a10:50c0::ad1:ff", "2a10:50c0::ad2:ff"
    };
    private static final String VIRTUAL_DNS_V4 = "10.111.222.1";
    private static final String VIRTUAL_ADDRESS_V4 = "10.111.222.2";
    private static final String VIRTUAL_DNS_V6 = "fd10:111:222::1";
    private static final String VIRTUAL_ADDRESS_V6 = "fd10:111:222::2";

    private static volatile boolean running;
    private static final AtomicLong blockedQueries = new AtomicLong();
    private static volatile String lastError;
    private static volatile int domainCount;
    private static volatile Set<String> whitelist = Collections.emptySet();
    private static volatile Set<String> customBlocks = Collections.emptySet();
    private static volatile Set<String> selectedApps = Collections.emptySet();
    private static volatile Set<String> exemptApps = Collections.emptySet();
    private static final AtomicLong totalQueries = new AtomicLong();
    private static volatile long startedAt;
    private static volatile String upstreamLabel;
    private static final Object historyLock = new Object();
    private static final LinkedHashMap<String, Integer> blockedHistory = new LinkedHashMap<>();
    private static final LinkedHashMap<String, Integer> allowedHistory = new LinkedHashMap<>();

    /**
     * Sessao do tunel: cada establish() cria uma sessao nova, e o leitor so pode
     * ler, escrever e limpar a sessao que ele mesmo abriu. Sem isso, o leitor
     * antigo (que fica preso no read() ate o fd fechar) terminava depois do
     * restart e fechava o tun NOVO: a tela continuava "Protegido", o tun0
     * continuava de pe, mas nada era bloqueado ate reiniciar tudo de novo.
     */
    private static final class Session {
        final int id;
        final ParcelFileDescriptor tun;
        final FileInputStream in;
        final FileOutputStream out;
        final Object writeLock = new Object();

        Session(int id, ParcelFileDescriptor tun, FileInputStream in, FileOutputStream out) {
            this.id = id;
            this.tun = tun;
            this.in = in;
            this.out = out;
        }
    }

    private final Object lifecycleLock = new Object();
    private volatile Session session;
    private int sessionSeq;
    private ExecutorService workers;
    /** Fd recem-criado pelo establish(), antes de virar sessao. */
    private ParcelFileDescriptor tun;
    private Thread reader;
    private Thread startThread;
    private volatile boolean stopping;
    private static volatile boolean starting;
    private volatile boolean startFromBoot;
    private volatile long lastNotificationUpdate;
    /**
     * Contador de geracao do ciclo de vida. So um start pode estar valendo por vez:
     * parar ou reiniciar incrementa o numero, e qualquer start antigo que ainda
     * esteja rodando desiste em vez de religar a VPN por cima do usuario.
     */
    private volatile int generation;
    private HashSet<String> blockedDomains;
    private volatile DnsUpstream upstreamDns;
    private volatile List<DnsUpstream> upstreamCandidates = Collections.emptyList();
    private volatile long lastUpstreamRefresh;
    private volatile DnsUpstream failedUpstream;
    private volatile long failedUpstreamAt;
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private NotificationManager notificationManager;
    private SharedPreferences prefs;

    public static boolean isRunning() {
        return running;
    }

    public static boolean isStarting() {
        return starting;
    }

    /** Consultas DNS que entraram na VPN desde que a protecao ligou. */
    public static long totalQueries() {
        return totalQueries.get();
    }

    /** elapsedRealtime em que a protecao subiu; 0 quando esta desligada. */
    public static long startedAt() {
        return startedAt;
    }

    /** DNS usado para repassar as consultas liberadas. */
    public static String upstreamLabel() {
        return upstreamLabel;
    }

    public static long blockedCount() {
        return blockedQueries.get();
    }

    public static String lastError() {
        return lastError;
    }

    public static int domainCount() {
        return domainCount;
    }

    public static Set<String> selectedApps() {
        return selectedApps;
    }

    /** Apps que o usuario liberou da VPN (o DNS deles passa direto). */
    public static Set<String> exemptApps() {
        return exemptApps;
    }

    public static Map<String, Integer> blockedHistorySnapshot() {
        synchronized (historyLock) {
            return new LinkedHashMap<>(blockedHistory);
        }
    }

    public static void clearBlockedHistory() {
        synchronized (historyLock) {
            blockedHistory.clear();
        }
    }

    /** Consultas liberadas nesta sessao; usadas para achar o dominio de um anuncio. */
    public static Map<String, Integer> allowedHistorySnapshot() {
        synchronized (historyLock) {
            return new LinkedHashMap<>(allowedHistory);
        }
    }

    public static void clearAllowedHistory() {
        synchronized (historyLock) {
            allowedHistory.clear();
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            notificationManager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            connectivityManager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            loadWhitelist();
            loadCustomBlocks();
            loadSelectedApps();
            loadExemptApps();
            createChannel();
            registerNetworkCallback();
        } catch (Throwable e) {
            Log.e(TAG, "Falha ao preparar o servico VPN", e);
        }
    }

    private void createChannel() {
        ensureChannels(this);
    }

    /**
     * Cria os canais usados pelo aviso da VPN. Nenhum canal e apagado nem recriado
     * com o servico rodando: apagar um canal em uso por um servico em primeiro plano
     * lanca SecurityException (Not allowed to delete channel ... with a foreground
     * service) e derruba o app. A importancia de um canal nao muda depois de criado,
     * entao o modo silencioso apenas troca de canal.
     */
    public static void ensureChannels(Context context) {
        if (Build.VERSION.SDK_INT < 26 || context == null) {
            return;
        }
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        try {
            createChannelIfMissing(manager, CHANNEL_NORMAL_ID, "Snoop Blocker VPN",
                    NotificationManager.IMPORTANCE_LOW);
            createChannelIfMissing(manager, CHANNEL_SILENT_ID, "Snoop Blocker VPN (silencioso)",
                    NotificationManager.IMPORTANCE_MIN);
        } catch (Throwable e) {
            Log.w(TAG, "Nao foi possivel preparar os canais de notificacao", e);
        }
    }

    private static void createChannelIfMissing(NotificationManager manager, String id,
                                               String name, int importance) {
        if (manager.getNotificationChannel(id) != null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(id, name, importance);
        channel.setDescription("Mantem o bloqueio de DNS ativo.");
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
    }

    /** Canal de acordo com o modo silencioso escolhido pelo usuario. */
    public static String channelIdFor(Context context) {
        return notificationsSilent(context) ? CHANNEL_SILENT_ID : CHANNEL_NORMAL_ID;
    }

    /**
     * Apaga o canal antigo (1.0.0 a 1.0.4). So roda com a VPN parada: com o servico
     * em primeiro plano a remocao do canal lanca SecurityException.
     */
    public static void cleanupLegacyChannel(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 26 || isRunning()) {
            return;
        }
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        try {
            if (manager.getNotificationChannel(CHANNEL_ID) != null) {
                manager.deleteNotificationChannel(CHANNEL_ID);
            }
        } catch (Throwable e) {
            Log.w(TAG, "Canal antigo mantido");
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            String action = intent == null ? null : intent.getAction();
            if (ACTION_STOP.equals(action)) {
                boolean keepAutoStart = intent.getBooleanExtra(EXTRA_KEEP_AUTO_START, false);
                synchronized (lifecycleLock) {
                    lastError = null;
                    stopVpnLocked();
                    if (!keepAutoStart && prefs != null) {
                        prefs.edit().putBoolean(KEY_AUTO_START, false).apply();
                    }
                }
                syncShortcut(this);
                stopSelf();
                return START_NOT_STICKY;
            }

            if (ACTION_RESTART.equals(action)) {
                restartForApps();
                return START_STICKY;
            }

            if (ACTION_REFRESH_UPSTREAM.equals(action)) {
                if (!running && !starting) {
                    stopSelf();
                    return START_NOT_STICKY;
                }
                lastUpstreamRefresh = 0;
                refreshUpstreamDns(true);
                return START_STICKY;
            }

            if (ACTION_REFRESH_NOTIFICATION.equals(action)) {
                ensureChannels(this);
                if (running || starting) {
                    startInForegroundSafe(running ? "Protegido" : "Iniciando",
                            running ? "VPN local ativa" : "Carregando a lista de domínios...");
                    return START_STICKY;
                }
                syncShortcut(this);
                stopSelf();
                return START_NOT_STICKY;
            }

            boolean fromBoot = intent != null
                    && intent.getBooleanExtra(EXTRA_FROM_BOOT, false);
            if (intent == null) {
                boolean shouldRestart = prefs != null
                        && (prefs.getBoolean(KEY_AUTO_START, false)
                        || prefs.getBoolean("running", false));
                if (!shouldRestart) {
                    stopSelf();
                    return START_NOT_STICKY;
                }
                fromBoot = true;
            }
            startFromBoot = fromBoot;
            if (!startFromBoot && prefs != null) {
                prefs.edit().putBoolean(KEY_AUTO_START, true).apply();
            }
            registerNetworkCallback();
            startInForegroundSafe("Iniciando", "Carregando a lista de domínios...");
            synchronized (lifecycleLock) {
                if (running || starting) return START_STICKY;
                lastError = null;
                stopping = false;
                starting = true;
                final int generationNow = generation;
                final Thread oldReader = reader;
                final Thread oldStart = startThread;
                startThread = new Thread(() -> {
                    joinQuietly(oldReader, 2500);
                    joinQuietly(oldStart, 15000);
                    synchronized (lifecycleLock) {
                        if (generationNow != generation || stopping) {
                            if (generationNow == generation) starting = false;
                            return;
                        }
                    }
                    startVpn(generationNow);
                }, "snoop-vpn-start");
                startThread.start();
            }
            return START_STICKY;
        } catch (Throwable e) {
            Log.e(TAG, "Falha ao processar comando da VPN", e);
            synchronized (lifecycleLock) {
                starting = false;
                running = false;
            }
            if (prefs != null) prefs.edit().putBoolean("running", false).apply();
            notifySafe("Falha ao iniciar", "Não foi possível iniciar a VPN.");
            try {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } catch (Throwable ignored) {
            }
            stopSelf();
            return START_NOT_STICKY;
        }
    }

    private static void joinQuietly(Thread thread, long timeoutMs) {
        if (thread == null || thread == Thread.currentThread() || !thread.isAlive()) return;
        try {
            thread.join(timeoutMs);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void startInForeground(Notification notification) {
        if (notificationManager != null) {
            notificationManager.cancel(SHORTCUT_NOTIFICATION_ID);
        }
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfoCompat.SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    /** Republica o aviso em primeiro plano; falha vira log, nunca crash. */
    private void startInForegroundSafe(String title, String text) {
        try {
            startInForeground(buildNotification(title, text));
        } catch (Throwable e) {
            Log.w(TAG, "Falha ao republicar o aviso da VPN", e);
            try {
                startInForeground(fallbackNotification(title, text));
            } catch (Throwable second) {
                Log.e(TAG, "Aviso da VPN nao pode ser publicado");
            }
        }
    }

    /** Aviso minimo, sem RemoteViews, usado se o aviso normal falhar. */
    private Notification fallbackNotification(String title, String text) {
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            builder = new Notification.Builder(this, CHANNEL_NORMAL_ID);
        } else {
            builder = new Notification.Builder(this);
        }
        return builder
                .setSmallIcon(R.drawable.ic_stat_shield_check)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    private void notifySafe(String title, String text) {
        if (notificationManager == null) return;
        try {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(title, text));
        } catch (Throwable first) {
            try {
                notificationManager.notify(NOTIFICATION_ID, fallbackNotification(title, text));
            } catch (Throwable second) {
                Log.w(TAG, "Aviso da VPN nao pode ser publicado");
            }
        }
    }

    private static final class ServiceInfoCompat {
        static final int SPECIAL_USE = android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
    }

    private boolean aborted(int generationNow) {
        return generationNow != generation || stopping;
    }

    private void startVpn(int generationNow) {
        try {
            if (blockedDomains == null) loadBlocklist();
            loadWhitelist();
            loadCustomBlocks();
            loadSelectedApps();
            loadExemptApps();
            if (aborted(generationNow)) return;

            upstreamDns = chooseUpstreamDns();
            upstreamLabel = labelFor(upstreamDns);
            Intent prepare = VpnService.prepare(this);
            // No boot e logo depois de uma atualizacao, o Android pode levar alguns
            // segundos para confirmar que a autorizacao da VPN continua valida. Antes de
            // desistir (e ficar sem protecao), tenta de novo por ate 30 s.
            int authAttempts = startFromBoot ? 7 : 1;
            for (int auth = 1; prepare != null && auth < authAttempts
                    && !aborted(generationNow); auth++) {
                Log.i(TAG, "Autorizacao da VPN ainda indisponivel; nova tentativa em 5 s");
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
                prepare = VpnService.prepare(this);
            }
            if (aborted(generationNow)) return;
            if (prepare != null) {
                Log.w(TAG, "VPN precisa de autorização do usuário");
                lastError = "Toque no aviso para autorizar a VPN.";
                running = false;
                startedAt = 0;
                if (prefs != null) prefs.edit().putBoolean("running", false).apply();
                // Mantem o aviso em primeiro plano, mas sem tentar establish() em loop:
                // cada tentativa acordava o aparelho a cada 10 s e esquentava a bateria.
                notifySafe("Reative a proteção", lastError);
                return;
            }

            tun = establishTunnel(startFromBoot ? 3 : 1, generationNow);
            if (aborted(generationNow)) {
                closeTun();
                return;
            }
            if (tun == null) {
                throw new IOException("O Android não autorizou a interface VPN.");
            }

            if (aborted(generationNow)) {
                closeTun();
                return;
            }
            ParcelFileDescriptor descriptor = tun;
            FileInputStream newInput = new FileInputStream(descriptor.getFileDescriptor());
            FileOutputStream newOutput = new FileOutputStream(descriptor.getFileDescriptor());
            Session newSession = new Session(++sessionSeq, descriptor, newInput, newOutput);
            session = newSession;
            tun = null;
            blockedQueries.set(0);
            totalQueries.set(0);
            startedAt = SystemClock.elapsedRealtime();
            clearBlockedHistory();
            clearAllowedHistory();
            running = true;
            lastError = null;
            if (prefs != null) prefs.edit().putBoolean("running", true).apply();
            updateNotification("Protegido", "VPN local ativa");
            startWorkers();

            reader = new Thread(() -> readLoop(newSession), "snoop-dns-reader");
            reader.start();
        } catch (Throwable e) {
            Log.e(TAG, "Falha ao iniciar VPN", e);
            lastError = e.getMessage() == null ? "Não foi possível iniciar a VPN." : e.getMessage();
            running = false;
            startedAt = 0;
            upstreamLabel = null;
            if (prefs != null) prefs.edit().putBoolean("running", false).apply();
            closeTun();
            notifySafe("Falha ao iniciar", lastError);
            try {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } catch (Throwable ignored) {
            }
            postShortcutAttention(this);
            stopSelf();
        } finally {
            if (generationNow == generation) {
                starting = false;
            }
        }
    }

    /**
     * Sobe o tunel preferindo DNS virtual IPv4 + IPv6. A rota IPv6 e so o
     * servidor virtual /128: nao ha rota padrao IPv6, entao o restante do
     * trafego IPv6 (inclusive 464XLAT das operadoras) segue pela rede de baixo.
     * Se algum aparelho recusar o endereco IPv6, cai para o desenho antigo
     * IPv4 + allowFamily em vez de ficar sem protecao.
     */
    private ParcelFileDescriptor establishTunnel(int attempts, int generationNow) {
        for (int attempt = 0; attempt < attempts && !aborted(generationNow); attempt++) {
            ParcelFileDescriptor descriptor = tryEstablish(true);
            if (descriptor != null) return descriptor;
            descriptor = tryEstablish(false);
            if (descriptor != null) return descriptor;
            if (attempt < attempts - 1) {
                Log.w(TAG, "VPN ainda não autorizada; nova tentativa em 2s");
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        return null;
    }

    private ParcelFileDescriptor tryEstablish(boolean ipv6) {
        try {
            Builder builder = new Builder();
            builder.setSession("Snoop Blocker");
            builder.addAddress(VIRTUAL_ADDRESS_V4, 32);
            builder.addDnsServer(VIRTUAL_DNS_V4);
            builder.addRoute(VIRTUAL_DNS_V4, 32);
            if (ipv6) {
                builder.addAddress(VIRTUAL_ADDRESS_V6, 128);
                builder.addDnsServer(VIRTUAL_DNS_V6);
                builder.addRoute(VIRTUAL_DNS_V6, 128);
            } else {
                // Sem endereco IPv6, allowFamily evita que o Android bloqueie
                // todo o IPv6 dos apps em redes moveis IPv6/464XLAT.
                builder.allowFamily(OsConstants.AF_INET6);
            }
            builder.setMtu(1500);
            builder.setBlocking(true);
            configureApps(builder);
            return builder.establish();
        } catch (AppSelectionException e) {
            throw e;
        } catch (Throwable e) {
            Log.w(TAG, "Nao foi possivel estabelecer a VPN"
                    + (ipv6 ? " com DNS IPv6" : ""), e);
            return null;
        }
    }

    /**
     * Aplica as listas de apps na interface VPN.
     *
     * Apps fora da VPN usam addDisallowedApplication; apps na VPN usam
     * addAllowedApplication. O Android nao deixa misturar as duas chamadas na
     * mesma VPN (lanca IllegalStateException), entao a lista de liberados tem
     * prioridade e a tela nunca deixa as duas preenchidas ao mesmo tempo.
     */
    private void configureApps(Builder builder) {
        Set<String> exempt = exemptApps;
        Set<String> allowed = selectedApps;
        if (!exempt.isEmpty()) {
            // Nao usa addDisallowedApplication: em aparelhos reais, liberar um
            // app assim fez o DNS de todos os apps passar por fora da VPN.
            // Em vez disso, inclui na VPN todos os apps com icone no launcher
            // menos os liberados (mesmo caminho da lista de inclusao, que
            // funciona). Apps instalados depois entram no proximo reinicio.
            int applied = 0;
            HashSet<String> included = new HashSet<>();
            Intent launcher = new Intent(Intent.ACTION_MAIN);
            launcher.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> resolved = getPackageManager().queryIntentActivities(launcher, 0);
            for (ResolveInfo info : resolved) {
                if (info.activityInfo == null) continue;
                String packageName = info.activityInfo.packageName;
                if (packageName == null || exempt.contains(packageName)
                        || !included.add(packageName)) continue;
                try {
                    builder.addAllowedApplication(packageName);
                    applied++;
                } catch (PackageManager.NameNotFoundException e) {
                    Log.w(TAG, "App nao esta instalado");
                }
            }
            if (!exempt.contains(getPackageName()) && included.add(getPackageName())) {
                try {
                    builder.addAllowedApplication(getPackageName());
                    applied++;
                } catch (PackageManager.NameNotFoundException ignored) {
                }
            }
            Log.i(TAG, "Apps na VPN: " + applied + " (todos menos "
                    + exempt.size() + " liberado(s))");
            if (applied == 0) {
                throw new AppSelectionException(
                        "Nenhum app para filtrar; protecao nao iniciada.");
            }
            return;
        }
        if (!allowed.isEmpty()) {
            int applied = 0;
            for (String packageName : allowed) {
                if (getPackageName().equals(packageName)) continue;
                try {
                    builder.addAllowedApplication(packageName);
                    applied++;
                } catch (PackageManager.NameNotFoundException e) {
                    Log.w(TAG, "App selecionado nao esta instalado");
                }
            }
            Log.i(TAG, "Apps na VPN: " + applied + " de " + allowed.size() + " selecionado(s)");
            if (applied == 0) {
                throw new AppSelectionException(
                        "Nenhum app selecionado esta instalado; protecao nao iniciada.");
            }
            return;
        }
        // Idem: o proprio app dentro da VPN para o teste de bloqueio valer.
        Log.i(TAG, "Apps na VPN: todos");
    }

    private static final class AppSelectionException extends RuntimeException {
        AppSelectionException(String message) {
            super(message);
        }
    }
    /**
     * Reinicia a VPN para aplicar a selecao de apps sem a corrida de parar por
     * fora e religar em um tempo fixo: o proprio servico encerra a sessao atual
     * e so chama startVpn() depois que o leitor antigo saiu.
     */
    private void restartForApps() {
        synchronized (lifecycleLock) {
            final Thread oldReader = reader;
            final Thread oldStart = startThread;
            stopVpnLocked();
            registerNetworkCallback();
            startInForegroundSafe("Reiniciando", "Aplicando a seleção de apps...");
            final int generationNow = generation;
            stopping = false;
            starting = true;
            startThread = new Thread(() -> {
                joinQuietly(oldReader, 2500);
                joinQuietly(oldStart, 15000);
                synchronized (lifecycleLock) {
                    if (generationNow != generation || stopping) {
                        if (generationNow == generation) starting = false;
                        return;
                    }
                }
                startVpn(generationNow);
            }, "snoop-vpn-restart");
            startThread.start();
        }
    }
    private void loadBlocklist() throws IOException {
        HashSet<String> domains = new HashSet<>(220000);
        loadDomainsAsset(domains, "snoop-dns.txt");
        // Suplemento pequeno e revisavel: hosts moveis de anuncios e endpoints DoH
        // conhecidos que faltavam na lista principal. Nao bloqueia google.com
        // nem googleapis.com inteiros, so subdominios especificos.
        loadDomainsAsset(domains, "snoop-dns-extra.txt");
        blockedDomains = domains;
        domainCount = domains.size();
        Log.i(TAG, "Lista DNS carregada: " + domainCount + " domínios");
    }

    private void loadDomainsAsset(HashSet<String> domains, String asset) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                getAssets().open(asset), StandardCharsets.UTF_8), 65536)) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String domain = normalizeDomain(line);
                if (domain != null) domains.add(domain);
            }
        }
    }

    private void registerNetworkCallback() {
        if (connectivityManager == null || networkCallback != null) return;
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                refreshUpstreamDns(true);
            }

            @Override
            public void onLost(Network network) {
                refreshUpstreamDns(true);
            }

            @Override
            public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
 // Mudancas de capacidade podem chegar em rajada; coalescer evita
 // recalcular a rede varias vezes por segundo.
 refreshUpstreamDns(false);
 }
        };
        try {
            NetworkRequest request = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build();
            connectivityManager.registerNetworkCallback(request, networkCallback);
        } catch (Throwable e) {
            Log.w(TAG, "Não foi possível acompanhar mudanças de rede", e);
            networkCallback = null;
        }
    }

    private void unregisterNetworkCallback() {
        if (connectivityManager == null || networkCallback == null) return;
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback);
        } catch (Throwable ignored) {
        }
        networkCallback = null;
    }

       private void refreshUpstreamDns(boolean force) {
        if (stopping) return;
        long now = SystemClock.elapsedRealtime();
        if (!force && now - lastUpstreamRefresh < 800) return;
        if (force && now - lastUpstreamRefresh < 150) return;
        lastUpstreamRefresh = now;
        DnsUpstream dns = chooseUpstreamDns();
        upstreamLabel = labelFor(dns);
        if (dns != null) {
            Log.i(TAG, "DNS upstream atualizado");
        }
    }

    private DnsUpstream chooseUpstreamDns() {
        List<DnsUpstream> candidates = new ArrayList<>();
        ConnectivityManager manager = connectivityManager;
        if (manager == null) {
            candidates.sort((a, b) -> Integer.compare(b.score, a.score));
            upstreamCandidates = Collections.unmodifiableList(candidates);
            upstreamDns = candidates.isEmpty() ? null : candidates.get(0);
            lastUpstreamRefresh = SystemClock.elapsedRealtime();
            return upstreamDns;
        }

        Network active = manager.getActiveNetwork();
        NetworkCapabilities activeCapabilities = active == null ? null
                : manager.getNetworkCapabilities(active);
        if (activeCapabilities != null
                && activeCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            active = null;
        }

        List<Network> networks = new ArrayList<>();
        Set<Network> seen = new HashSet<>();
        if (active != null) {
            networks.add(active);
            seen.add(active);
        }
        for (Network network : manager.getAllNetworks()) {
            NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
            if (capabilities == null
                    || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                continue;
            }
            if (seen.add(network)) networks.add(network);
        }

        boolean hasAnyGlobalIpv6 = false;
        boolean hasAnyIpv4 = false;
        boolean hasInternetNetwork = false;
        for (Network network : networks) {
            NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
            if (capabilities == null
                    || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                continue;
            }
            boolean wifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
            boolean cellular = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
            boolean hasInternet = capabilities.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_INTERNET);
            if (!wifi && !hasInternet) continue;
            hasInternetNetwork |= hasInternet;

            int score = (network.equals(active) ? 1000 : 0)
                    + (capabilities.hasCapability(
                            NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? 100 : 0)
                    + (wifi ? 5 : 0)
                    + (cellular ? 4 : 0);
            LinkProperties properties = manager.getLinkProperties(network);
            // DNS IPv6 so entra quando a rede realmente tem um endereco IPv6 global.
            // Sem isso, um fec0:: (que nao sai do lugar) virava o servidor preferido
            // e cada consulta esperava o timeout antes de tentar o IPv4.
            boolean hasGlobalIpv6 = properties != null
                    && hasGlobalIpv6Address(properties);
            hasAnyGlobalIpv6 |= hasGlobalIpv6;
            hasAnyIpv4 |= properties != null && hasIpv4Address(properties);
            if (properties != null) {
                for (InetAddress address : properties.getDnsServers()) {
                    if (!isUsableDnsAddress(address)) continue;
                    if (address instanceof Inet6Address) {
                        if (!hasGlobalIpv6) continue;
                        addUpstreamCandidate(candidates, network, address, score - 15, false);
                        continue;
                    }
                    addUpstreamCandidate(candidates, network, address, score + 10, false);
                }
            }
            if (hasInternet) {
                addFallbackUpstreams(candidates, network, score - 100, hasGlobalIpv6);
            }
        }

        if (reinforcedDnsEnabled() && hasInternetNetwork) {
            // Modo reforcado: a lista local bloqueia primeiro; o que ela libera
            // vai ao resolvedor de filtragem, que filtra o que a lista estatica nao conhece.
            // DNS da rede e reservas publicas continuam depois, como fallback.
            addReinforcedUpstreams(candidates, active, hasAnyGlobalIpv6,
                    hasAnyGlobalIpv6 && !hasAnyIpv4);
        }

        candidates.sort((a, b) -> Integer.compare(b.score, a.score));
        upstreamCandidates = Collections.unmodifiableList(candidates);
        upstreamDns = candidates.isEmpty() ? null : candidates.get(0);
        // O servidor que acabou de falhar continua marcado: recar na troca de rede
        // fazia a primeira consulta de cada app pagar o mesmo timeout de novo.
        // Os candidatos sao objetos novos a cada calculo, entao a comparacao e
        // pelo endereco, nao pela identidade do objeto.
        if (failedUpstream != null) {
            failedUpstream = findCandidate(candidates, failedUpstream);
        }
        lastUpstreamRefresh = SystemClock.elapsedRealtime();
        return upstreamDns;
    }

    private static DnsUpstream findCandidate(List<DnsUpstream> candidates, DnsUpstream wanted) {
        for (DnsUpstream candidate : candidates) {
            if (candidate.dns.equals(wanted.dns)) return candidate;
        }
        return null;
    }

    private boolean reinforcedDnsEnabled() {
        return prefs == null || prefs.getBoolean(KEY_REINFORCED_DNS, true);
    }

    private static void addReinforcedUpstreams(List<DnsUpstream> candidates, Network network,
            boolean hasGlobalIpv6, boolean preferIpv6) {
        int score = 3000;
        if (preferIpv6) {
            for (String value : REINFORCED_DNS_V6) {
                addUpstreamAddress(candidates, network, value, score--, true);
            }
        }
        for (String value : REINFORCED_DNS_V4) {
            addUpstreamAddress(candidates, network, value, score--, true);
        }
        if (hasGlobalIpv6 && !preferIpv6) {
            for (String value : REINFORCED_DNS_V6) {
                addUpstreamAddress(candidates, network, value, score--, true);
            }
        }
    }

    private static void addUpstreamAddress(List<DnsUpstream> candidates, Network network,
            String value, int score, boolean reinforced) {
        try {
            addUpstreamCandidate(candidates, network, InetAddress.getByName(value),
                    score, reinforced);
        } catch (Exception ignored) {
            // Um aparelho sem IPv6 simplesmente nao usa o servidor IPv6.
        }
    }

    private static boolean hasGlobalIpv6Address(LinkProperties properties) {
        for (LinkAddress address : properties.getLinkAddresses()) {
            InetAddress value = address.getAddress();
            if (value instanceof Inet6Address && !value.isLinkLocalAddress()
                    && !value.isLoopbackAddress()) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasIpv4Address(LinkProperties properties) {
        for (LinkAddress address : properties.getLinkAddresses()) {
            InetAddress value = address.getAddress();
            if (value instanceof Inet4Address && !value.isLoopbackAddress()
                    && !value.isLinkLocalAddress()) {
                return true;
            }
        }
        return false;
    }

    private static void addUpstreamCandidate(List<DnsUpstream> candidates,
            Network network, InetAddress address, int score, boolean reinforced) {
        // O socket de encaminhamento sai pela rede padrao, entao o mesmo endereco
        // vindo de duas redes seria tentado duas vezes com dois timeouts.
        for (DnsUpstream existing : candidates) {
            if (existing.dns.equals(address)) {
                if (score > existing.score) {
                    candidates.remove(existing);
                    break;
                }
                return;
            }
        }
        candidates.add(new DnsUpstream(network, address, score, reinforced));
    }

    private static void addFallbackUpstreams(List<DnsUpstream> candidates,
            Network network, int score, boolean hasGlobalIpv6) {
        for (String value : FALLBACK_DNS_V4) {
            addFallbackUpstream(candidates, network, value, score);
        }
        if (hasGlobalIpv6) {
            for (String value : FALLBACK_DNS_V6) {
                addFallbackUpstream(candidates, network, value, score - 15);
            }
        }
    }

    private static void addFallbackUpstream(List<DnsUpstream> candidates,
            Network network, String value, int score) {
        try {
            addUpstreamCandidate(candidates, network, InetAddress.getByName(value), score, false);
        } catch (Exception ignored) {
            // Um aparelho sem IPv6 simplesmente nao usa o fallback IPv6.
        }
    }

    private static boolean isUsableDnsAddress(InetAddress address) {
        if (!(address instanceof Inet4Address) && !(address instanceof Inet6Address)) {
            return false;
        }
        return !address.isAnyLocalAddress()
                && !address.isLoopbackAddress()
                && !address.isMulticastAddress()
                && !address.isLinkLocalAddress();
    }
 private static String labelFor(DnsUpstream dns) {
        if (dns == null || dns.dns == null) return null;
        return dns.reinforced
                ? "Reforcado " + dns.dns.getHostAddress()
                : dns.dns.getHostAddress();
    }

    private void readLoop(Session sessionNow) {
        byte[] packet = new byte[32767];
        try {
            while (running && session == sessionNow) {
                int length = sessionNow.in.read(packet);
                if (length < 0) break;
                if (length == 0) {
                    // Alguns kernels retornam 0 sem bloquear quando não há pacote.
                    // Sem esta pausa o leitor vira um loop de 100% de CPU.
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    continue;
                }
                dispatch(sessionNow, Arrays.copyOf(packet, length));
            }
        } catch (Throwable e) {
            if (session == sessionNow && running && !stopping) {
                Log.e(TAG, "Leitura da VPN terminou", e);
                lastError = "A VPN foi interrompida pelo Android.";
            }
        } finally {
            // So a sessao que ainda esta no ar pode derrubar o servico. Um leitor
            // antigo que acordou depois do restart nao pode fechar o tun novo.
            if (session == sessionNow) {
                synchronized (lifecycleLock) {
                    running = false;
                    starting = false;
                    startedAt = 0;
                    upstreamLabel = null;
                    upstreamDns = null;
                    upstreamCandidates = Collections.emptyList();
                    failedUpstream = null;
                    closeTun();
                }
                if (prefs != null) prefs.edit().putBoolean("running", false).apply();
                try {
                    stopForeground(STOP_FOREGROUND_REMOVE);
                } catch (Throwable ignored) {
                }
                try {
                    stopSelf();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * Uma consulta travada no servidor DNS nao pode segurar as outras: todo o DNS
     * do aparelho passa por aqui. Com um pool pequeno o leitor continua lendo o
     * tun e a fila nao cresce sem limite.
     */
    private void dispatch(Session sessionNow, byte[] packet) {
        ExecutorService pool = workers;
        if (pool == null) {
            answer(sessionNow, packet);
            return;
        }
        try {
            pool.execute(() -> answer(sessionNow, packet));
        } catch (RejectedExecutionException full) {
            // Fila cheia: o cliente repete a consulta. Empilhar so aumentaria a
            // memoria e o atraso de quem ja esta travado.
        }
    }

    private void answer(Session sessionNow, byte[] packet) {
        try {
            byte[] response = handlePacket(packet, packet.length);
            if (response == null || session != sessionNow) return;
            synchronized (sessionNow.writeLock) {
                sessionNow.out.write(response);
            }
        } catch (IOException ignored) {
            // Sessao encerrando: o proximo pacote ja usa o tun novo.
        } catch (Throwable e) {
            Log.w(TAG, "Falha ao responder consulta DNS", e);
        }
    }

    private void startWorkers() {
        if (workers != null) return;
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "snoop-dns-worker");
            thread.setDaemon(true);
            return thread;
        };
        ThreadPoolExecutor pool = new ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(128), factory);
        pool.allowCoreThreadTimeOut(true);
        workers = pool;
    }

    private void stopWorkers() {
        ExecutorService pool = workers;
        workers = null;
        if (pool != null) pool.shutdownNow();
    }

    private byte[] handlePacket(byte[] packet, int length) {
        if (length < 1) return null;
        int version = (packet[0] >> 4) & 0x0F;
        if (version == 4) return handleIpv4Packet(packet, length);
        if (version == 6) return handleIpv6Packet(packet, length);
        return null;
    }

    private byte[] handleIpv4Packet(byte[] packet, int length) {
        if (length < 28) return null;
        int ihl = (packet[0] & 0x0F) * 4;
        if (ihl < 20 || length < ihl + 8) return null;
        if ((packet[9] & 0xFF) != 17) return null;

        int fragment = ((packet[6] & 0xFF) << 8) | (packet[7] & 0xFF);
        if ((fragment & 0x3FFF) != 0) return null;
        if (!isVirtualDnsV4Destination(packet)) return null;
        int totalLength = ((packet[2] & 0xFF) << 8) | (packet[3] & 0xFF);
        if (totalLength < ihl + 8 || totalLength > length) return null;
        int end = totalLength;

        int srcPort = ((packet[ihl] & 0xFF) << 8) | (packet[ihl + 1] & 0xFF);
        int dstPort = ((packet[ihl + 2] & 0xFF) << 8) | (packet[ihl + 3] & 0xFF);
        if (dstPort != 53 || srcPort == 0) return null;

        int udpLength = ((packet[ihl + 4] & 0xFF) << 8) | (packet[ihl + 5] & 0xFF);
        int dnsLength = udpLength - 8;
        int dnsStart = ihl + 8;
        if (dnsLength < 12 || dnsStart + dnsLength > end) return null;

        byte[] dns = Arrays.copyOfRange(packet, dnsStart, dnsStart + dnsLength);
        byte[] answer = handleDnsQuery(dns);
        if (answer == null) return null;
        return buildResponsePacket(packet, ihl, srcPort, answer);
    }

    private byte[] handleIpv6Packet(byte[] packet, int length) {
        if (length < 48) return null;
        if (!isVirtualDnsV6Destination(packet)) return null;
        int payloadLength = ((packet[4] & 0xFF) << 8) | (packet[5] & 0xFF);
        if (payloadLength == 0 || 40 + payloadLength > length) return null;
        int end = Math.min(length, 40 + payloadLength);
        int nextHeader = packet[6] & 0xFF;
        int offset = 40;
        int extensions = 0;
        while (nextHeader == 0 || nextHeader == 43 || nextHeader == 60
                || nextHeader == 51) {
            if (offset + 2 > end || ++extensions > 8) return null;
            int following = packet[offset] & 0xFF;
            int headerLength = nextHeader == 51
                    ? ((packet[offset + 1] & 0xFF) + 2) * 4
                    : ((packet[offset + 1] & 0xFF) + 1) * 8;
            offset += headerLength;
            if (offset > end) return null;
            nextHeader = following;
        }
        // Fragmento (44), ESP (50) e qualquer outro protocolo nao sao DNS UDP
        // simples para o servidor virtual; a rota /128 nao captura o resto.
        if (nextHeader != 17 || end < offset + 8) return null;

        int srcPort = ((packet[offset] & 0xFF) << 8) | (packet[offset + 1] & 0xFF);
        int dstPort = ((packet[offset + 2] & 0xFF) << 8) | (packet[offset + 3] & 0xFF);
        if (dstPort != 53 || srcPort == 0) return null;

        int udpLength = ((packet[offset + 4] & 0xFF) << 8)
                | (packet[offset + 5] & 0xFF);
        int dnsLength = udpLength - 8;
        int dnsStart = offset + 8;
        if (dnsLength < 12 || dnsStart + dnsLength > end) return null;

        byte[] dns = Arrays.copyOfRange(packet, dnsStart, dnsStart + dnsLength);
        byte[] answer = handleDnsQuery(dns);
        if (answer == null) return null;
        return buildIpv6ResponsePacket(packet, srcPort, answer);
    }

    private static boolean isVirtualDnsV4Destination(byte[] packet) {
        return packet.length >= 20
                && (packet[16] & 0xFF) == 10
                && (packet[17] & 0xFF) == 111
                && (packet[18] & 0xFF) == 222
                && (packet[19] & 0xFF) == 1;
    }

    private static boolean isVirtualDnsV6Destination(byte[] packet) {
        if (packet.length < 40) return false;
        byte[] expected = {
                (byte) 0xfd, 0x10, 0x01, 0x11, 0x02, 0x22,
                0, 0, 0, 0, 0, 0, 0, 0, 0, 1
        };
        for (int i = 0; i < expected.length; i++) {
            if (packet[24 + i] != expected[i]) return false;
        }
        return true;
    }

    private byte[] handleDnsQuery(byte[] dns) {
        DnsQuery query = parseQuery(dns);
        if (query == null) return null;
        totalQueries.incrementAndGet();

        if (isBlocked(query.name)) {
            blockedQueries.incrementAndGet();
            recordBlocked(query.name);
            maybeUpdateNotification();
            return errorResponse(dns, query, 3);
        }

        byte[] answer = forwardQuery(dns);
        // CNAME cloaking: um nome aparentemente liberado pode apontar para um
        // dominio de anuncio/rastreador. Se o alvo estiver na lista local ou
        // nos bloqueios personalizados, a resposta nao e entregue. Excecao no
        // nome consultado vale para a cadeia dele; excecao no alvo tambem e
        // respeitada dentro de isBlocked().
        String cnameTarget = answer == null || isWhitelisted(query.name)
                ? null : blockedCnameTarget(dns, answer);
        if (cnameTarget != null) {
            blockedQueries.incrementAndGet();
            recordBlocked(query.name);
            Log.i(TAG, "CNAME bloqueado");
            maybeUpdateNotification();
            return errorResponse(dns, query, 3);
        }

        recordAllowed(query.name);
        return answer == null ? errorResponse(dns, query, 2) : answer;
    }

    private boolean isBlocked(String host) {
        if (isWhitelisted(host)) return false;
        if (isCustomBlocked(host)) return true;
        String current = host;
        while (current != null && !current.isEmpty()) {
            if (blockedDomains != null && blockedDomains.contains(current)) return true;
            int dot = current.indexOf('.');
            if (dot < 0) break;
            current = current.substring(dot + 1);
        }
        return false;
    }

    private boolean isCustomBlocked(String host) {
        String current = host;
        while (current != null && !current.isEmpty()) {
            if (customBlocks.contains(current)) return true;
            int dot = current.indexOf('.');
            if (dot < 0) break;
            current = current.substring(dot + 1);
        }
        return false;
    }

    private boolean isWhitelisted(String host) {
        String current = host;
        while (current != null && !current.isEmpty()) {
            if (whitelist.contains(current)) return true;
            int dot = current.indexOf('.');
            if (dot < 0) break;
            current = current.substring(dot + 1);
        }
        return false;
    }

    private void loadWhitelist() {
        Set<String> stored = prefs == null
                ? Collections.emptySet()
                : prefs.getStringSet(KEY_WHITELIST, Collections.emptySet());
        HashSet<String> copy = new HashSet<>();
        for (String value : stored) {
            String domain = normalizeDomain(value);
            if (domain != null) copy.add(domain);
        }
        whitelist = Collections.unmodifiableSet(copy);
        Log.i(TAG, "Exceções carregadas: " + whitelist.size());
    }

    public static void setWhitelist(Collection<String> domains) {
        HashSet<String> copy = new HashSet<>();
        if (domains != null) {
            for (String value : domains) {
                String domain = normalizeDomain(value);
                if (domain != null) copy.add(domain);
            }
        }
        whitelist = Collections.unmodifiableSet(copy);
        Log.i(TAG, "Exceções atualizadas: " + whitelist.size());
    }

    private void loadCustomBlocks() {
        Set<String> stored = prefs == null
                ? Collections.emptySet()
                : prefs.getStringSet(KEY_CUSTOM_BLOCKS, Collections.emptySet());
        HashSet<String> copy = new HashSet<>();
        for (String value : stored) {
            String domain = normalizeDomain(value);
            if (domain != null) copy.add(domain);
        }
        customBlocks = Collections.unmodifiableSet(copy);
        Log.i(TAG, "Bloqueios personalizados carregados: " + customBlocks.size());
    }

    public static void setCustomBlocks(Collection<String> domains) {
        HashSet<String> copy = new HashSet<>();
        if (domains != null) {
            for (String value : domains) {
                String domain = normalizeDomain(value);
                if (domain != null) copy.add(domain);
            }
        }
        customBlocks = Collections.unmodifiableSet(copy);
        Log.i(TAG, "Bloqueios personalizados atualizados: " + customBlocks.size());
    }

    private void loadSelectedApps() {
        Set<String> stored = prefs == null
                ? Collections.emptySet()
                : prefs.getStringSet(KEY_APPS, Collections.emptySet());
        HashSet<String> copy = new HashSet<>();
        for (String value : stored) {
            String packageName = normalizePackage(value);
            if (packageName != null) copy.add(packageName);
        }
        selectedApps = Collections.unmodifiableSet(copy);
        Log.i(TAG, "Apps na VPN carregados: " + (copy.isEmpty() ? "todos" : copy.size()));
    }

    private void loadExemptApps() {
        Set<String> stored = prefs == null
                ? Collections.emptySet()
                : prefs.getStringSet(KEY_APPS_EXEMPT, Collections.emptySet());
        HashSet<String> copy = new HashSet<>();
        for (String value : stored) {
            String packageName = normalizePackage(value);
            if (packageName != null) copy.add(packageName);
        }
        exemptApps = Collections.unmodifiableSet(copy);
        Log.i(TAG, "Apps fora da VPN carregados: " + copy.size());
    }

    public static void setExemptApps(Collection<String> packages) {
        HashSet<String> copy = new HashSet<>();
        if (packages != null) {
            for (String value : packages) {
                String packageName = normalizePackage(value);
                if (packageName != null) copy.add(packageName);
            }
        }
        exemptApps = Collections.unmodifiableSet(copy);
        Log.i(TAG, "Apps fora da VPN atualizados: " + copy.size());
    }

    public static void setSelectedApps(Collection<String> packages) {
        HashSet<String> copy = new HashSet<>();
        if (packages != null) {
            for (String value : packages) {
                String packageName = normalizePackage(value);
                if (packageName != null) copy.add(packageName);
            }
        }
        selectedApps = Collections.unmodifiableSet(copy);
        Log.i(TAG, "Apps na VPN atualizados: " + (copy.isEmpty() ? "todos" : copy.size()));
    }

    private static String normalizePackage(String value) {
        if (value == null) return null;
        String packageName = value.trim();
        if (packageName.isEmpty() || packageName.length() > 255) return null;
        if (!packageName.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) return null;
        return packageName;
    }

    private static void recordBlocked(String host) {
        recordDns(host, blockedHistory);
    }

    private static void recordAllowed(String host) {
        if (host == null || host.indexOf('.') < 0) return;
        if (host.endsWith(".arpa") || host.endsWith(".local")
                || host.endsWith(".lan") || host.endsWith(".home.arpa")) return;
        recordDns(host, allowedHistory);
    }

    private static void recordDns(String host, LinkedHashMap<String, Integer> history) {
        if (host == null || host.isEmpty()) return;
        synchronized (historyLock) {
            Integer previous = history.remove(host);
            history.put(host, previous == null ? 1 : previous + 1);
            while (history.size() > MAX_HISTORY) {
                Iterator<String> iterator = history.keySet().iterator();
                if (!iterator.hasNext()) break;
                iterator.next();
                iterator.remove();
            }
        }
    }

    private static String normalizeDomain(String value) {
        if (value == null) return null;
        String domain = value.trim().toLowerCase(Locale.US);
        while (domain.endsWith(".")) domain = domain.substring(0, domain.length() - 1);
        if (domain.isEmpty() || domain.length() > 253 || domain.indexOf('.') < 0) return null;
        boolean ascii = true;
        for (int i = 0; i < domain.length(); i++) {
            char c = domain.charAt(i);
            if (c > 127) {
                ascii = false;
                break;
            }
            if (c <= 32 || c == 127) return null;
        }
        if (!ascii) {
            try {
                domain = IDN.toASCII(domain, IDN.ALLOW_UNASSIGNED)
                        .toLowerCase(Locale.US);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        if (domain.length() > 253) return null;
        String[] labels = domain.split("\\.", -1);
        if (labels.length < 2) return null;
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63
                    || label.startsWith("-") || label.endsWith("-")) {
                return null;
            }
            for (int i = 0; i < label.length(); i++) {
                char c = label.charAt(i);
                boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                        || c == '-' || c == '_';
                if (!ok) return null;
            }
        }
        return domain;
    }
    private DnsQuery parseQuery(byte[] dns) {
        if (dns.length < 12) return null;
        int flags = ((dns[2] & 0xFF) << 8) | (dns[3] & 0xFF);
        if ((flags & 0x8000) != 0) return null;
        int questions = ((dns[4] & 0xFF) << 8) | (dns[5] & 0xFF);
        if (questions != 1) return null;

        StringBuilder name = new StringBuilder();
        int position = 12;
        while (true) {
            if (position >= dns.length) return null;
            int labelLength = dns[position++] & 0xFF;
            if (labelLength == 0) break;
            if ((labelLength & 0xC0) != 0 || labelLength > 63 || position + labelLength > dns.length) return null;
            if (name.length() > 0) name.append('.');
            if (name.length() + labelLength > 253) return null;
            for (int i = 0; i < labelLength; i++) {
                int c = dns[position++] & 0xFF;
                if (c < 33 || c > 126) return null;
                name.append(Character.toLowerCase((char) c));
            }
        }
        if (position + 4 > dns.length || name.length() == 0) return null;
        int qtype = ((dns[position] & 0xFF) << 8) | (dns[position + 1] & 0xFF);
        int qclass = ((dns[position + 2] & 0xFF) << 8) | (dns[position + 3] & 0xFF);
        position += 4;
        String normalized = normalizeDomain(name.toString());
        if (normalized == null) return null;
        return new DnsQuery(normalized, position, qtype, qclass);
    }

    private byte[] errorResponse(byte[] query, DnsQuery parsed, int rcode) {
        int questionLength = parsed.questionEnd - 12;
        if (questionLength < 5 || 12 + questionLength > query.length) return null;
        byte[] response = new byte[12 + questionLength];
        response[0] = query[0];
        response[1] = query[1];
        response[2] = (byte) (0x80 | (query[2] & 0x01));
        response[3] = (byte) (0x80 | (rcode & 0x0F));
        response[4] = 0;
        response[5] = 1;
        response[6] = 0;
        response[7] = 0;
        response[8] = 0;
        response[9] = 0;
        response[10] = 0;
        response[11] = 0;
        System.arraycopy(query, 12, response, 12, questionLength);
        return response;
    }

    /**
     * Procura CNAME/DNAME bloqueado na secao de respostas. Parser defensivo:
     * limites de contagem e de tamanho, compressao com teto de saltos e
     * deteccao de loop. Resposta malformada retorna null (entrega o upstream,
     * que no modo reforcado ja e o resolvedor de filtragem) em vez de derrubar a resolucao.
     */
    private String blockedCnameTarget(byte[] query, byte[] response) {
        if (query.length < 2 || response.length < 12) return null;
        if (response[0] != query[0] || response[1] != query[1]) return null;
        int flags = ((response[2] & 0xFF) << 8) | (response[3] & 0xFF);
        if ((flags & 0x8000) == 0 || (flags & 0x000F) != 0) return null;
        int questions = ((response[4] & 0xFF) << 8) | (response[5] & 0xFF);
        int answers = ((response[6] & 0xFF) << 8) | (response[7] & 0xFF);
        if (questions > 4 || answers > 256) return null;

        int position = 12;
        for (int i = 0; i < questions; i++) {
            DnsName question = readDnsName(response, position);
            if (question == null) return null;
            position = question.nextOffset;
            if (position + 4 > response.length) return null;
            position += 4;
        }
        for (int i = 0; i < answers; i++) {
            DnsName owner = readDnsName(response, position);
            if (owner == null) return null;
            position = owner.nextOffset;
            if (position + 10 > response.length) return null;
            int type = ((response[position] & 0xFF) << 8)
                    | (response[position + 1] & 0xFF);
            int dataLength = ((response[position + 8] & 0xFF) << 8)
                    | (response[position + 9] & 0xFF);
            int dataStart = position + 10;
            if (dataStart + dataLength > response.length) return null;
            if (type == 5 || type == 39) {
                DnsName target = readDnsName(response, dataStart);
                if (target != null && target.nextOffset <= dataStart + dataLength
                        && isBlocked(target.name)) {
                    return target.name;
                }
            }
            position = dataStart + dataLength;
        }
        return null;
    }

    private static DnsName readDnsName(byte[] message, int offset) {
        if (offset < 0 || offset >= message.length) return null;
        StringBuilder name = new StringBuilder();
        Set<Integer> visited = new HashSet<>();
        int position = offset;
        int nextOffset = -1;
        int jumps = 0;
        while (true) {
            if (position >= message.length || !visited.add(position)) return null;
            int labelLength = message[position] & 0xFF;
            if (labelLength == 0) {
                if (nextOffset < 0) nextOffset = position + 1;
                break;
            }
            if ((labelLength & 0xC0) == 0xC0) {
                if (position + 1 >= message.length) return null;
                int pointer = ((labelLength & 0x3F) << 8)
                        | (message[position + 1] & 0xFF);
                if (pointer >= message.length || ++jumps > 16) return null;
                if (nextOffset < 0) nextOffset = position + 2;
                position = pointer;
                continue;
            }
            if ((labelLength & 0xC0) != 0 || labelLength > 63) return null;
            position++;
            if (position + labelLength > message.length) return null;
            if (name.length() > 0) name.append('.');
            if (name.length() + labelLength > 253) return null;
            for (int i = 0; i < labelLength; i++) {
                int c = message[position++] & 0xFF;
                if (c < 33 || c > 126) return null;
                name.append(Character.toLowerCase((char) c));
            }
        }
        return new DnsName(name.toString(), nextOffset);
    }

       private byte[] forwardQuery(byte[] query) {
 List<DnsUpstream> candidates = upstreamCandidates;
 if (candidates.isEmpty()
 && SystemClock.elapsedRealtime() - lastUpstreamRefresh >= 1500) {
 refreshUpstreamDns(true);
 candidates = upstreamCandidates;
 }
 if (candidates.isEmpty()) return null;

        long now = SystemClock.elapsedRealtime();
        DnsUpstream preferred = upstreamDns;
        boolean preferredCooling = preferred != null
                && preferred == failedUpstream
                && now - failedUpstreamAt < UPSTREAM_FAILURE_BACKOFF_MS;
        int attempts = 0;
        if (preferred != null && !preferredCooling) {
            byte[] answer = queryUpstream(query, preferred, UPSTREAM_TIMEOUT_MS);
            if (answer != null) {
                upstreamDns = preferred;
                upstreamLabel = labelFor(preferred);
                failedUpstream = null;
                return answer;
            }
            failedUpstream = preferred;
            failedUpstreamAt = SystemClock.elapsedRealtime();
            attempts++;
        }

        for (DnsUpstream candidate : candidates) {
            if (candidate == preferred) continue;
            if (candidate == failedUpstream
                    && now - failedUpstreamAt < UPSTREAM_FAILURE_BACKOFF_MS) {
                continue;
            }
            byte[] answer = queryUpstream(query, candidate, UPSTREAM_FALLBACK_TIMEOUT_MS);
            if (answer != null) {
                upstreamDns = candidate;
                upstreamLabel = labelFor(candidate);
                failedUpstream = null;
                return answer;
            }
            failedUpstream = candidate;
            failedUpstreamAt = now;
            attempts++;
            if (attempts >= 3) break;
        }
        return null;
    }

    private byte[] queryUpstream(byte[] query, DnsUpstream candidate, int timeoutMs) {
        if (candidate == null || candidate.dns == null) return null;
        DatagramSocket socket = null;
        try {
            socket = openDnsSocket(candidate);
            if (socket == null) return null;
            if (!protect(socket)) {
                Log.w(TAG, "Não foi possível proteger o socket de DNS");
                return null;
            }
            socket.connect(candidate.dns, 53);
            byte[] outgoing = capEdnsUdpSize(query, 1232);
            DatagramPacket request = new DatagramPacket(
                    outgoing, outgoing.length, candidate.dns, 53);
            socket.send(request);
            long deadline = SystemClock.elapsedRealtime() + timeoutMs;
            byte[] buffer = new byte[8192];
            while (true) {
                long remaining = deadline - SystemClock.elapsedRealtime();
                if (remaining <= 0) return null;
                socket.setSoTimeout((int) Math.max(1, remaining));
                DatagramPacket response = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(response);
                } catch (SocketTimeoutException timeout) {
                    return null;
                }
                int length = response.getLength();
                if (length > 4096) continue;
                byte[] answer = Arrays.copyOf(buffer, length);
                int validation = validateUpstreamResponse(query, answer);
                if (validation > 0) return answer;
                if (validation < 0) return null;
                // Resposta invalida ou de outra consulta: descarta e espera a
                // correta ate o timeout, sem aceitar spoof/lixo como resposta.
            }
        } catch (Throwable e) {
            Log.w(TAG, "DNS upstream nao respondeu");
            return null;
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 1 = valida, 0 = descartar e aguardar, -1 = valida mas truncada. */
    private int validateUpstreamResponse(byte[] query, byte[] response) {
        if (query.length < 12 || response.length < 12 || response.length > 4096) return 0;
        if (response[0] != query[0] || response[1] != query[1]) return 0;
        int flags = ((response[2] & 0xFF) << 8) | (response[3] & 0xFF);
        int queryFlags = ((query[2] & 0xFF) << 8) | (query[3] & 0xFF);
        if ((flags & 0x8000) == 0) return 0;
        if (((flags >> 11) & 0x0F) != ((queryFlags >> 11) & 0x0F)) return 0;
        int questions = ((response[4] & 0xFF) << 8) | (response[5] & 0xFF);
        if (questions != 1) return 0;
        DnsQuery expected = parseQuery(query);
        DnsName actual = readDnsName(response, 12);
        if (expected == null || actual == null) return 0;
        String actualName = normalizeDomain(actual.name);
        if (actualName == null || !actualName.equals(expected.name)) return 0;
        int position = actual.nextOffset;
        if (position + 4 > response.length) return 0;
        int qtype = ((response[position] & 0xFF) << 8) | (response[position + 1] & 0xFF);
        int qclass = ((response[position + 2] & 0xFF) << 8) | (response[position + 3] & 0xFF);
        if (qtype != expected.type || qclass != expected.dnsClass) return 0;
        if ((flags & 0x0200) != 0) return -1;
        return 1;
    }

    private byte[] capEdnsUdpSize(byte[] query, int maxUdpSize) {
        byte[] outgoing = Arrays.copyOf(query, query.length);
        if (outgoing.length < 12) return outgoing;
        int questions = ((outgoing[4] & 0xFF) << 8) | (outgoing[5] & 0xFF);
        int answers = ((outgoing[6] & 0xFF) << 8) | (outgoing[7] & 0xFF);
        int authorities = ((outgoing[8] & 0xFF) << 8) | (outgoing[9] & 0xFF);
        int additionals = ((outgoing[10] & 0xFF) << 8) | (outgoing[11] & 0xFF);
        if (questions > 4 || answers > 256 || authorities > 256 || additionals > 256) {
            return outgoing;
        }
        int position = 12;
        for (int i = 0; i < questions; i++) {
            DnsName name = readDnsName(outgoing, position);
            if (name == null) return outgoing;
            position = name.nextOffset + 4;
            if (position > outgoing.length) return outgoing;
        }
        int records = answers + authorities + additionals;
        for (int i = 0; i < records; i++) {
            DnsName name = readDnsName(outgoing, position);
            if (name == null) return outgoing;
            position = name.nextOffset;
            if (position + 10 > outgoing.length) return outgoing;
            int type = ((outgoing[position] & 0xFF) << 8)
                    | (outgoing[position + 1] & 0xFF);
            int dataLength = ((outgoing[position + 8] & 0xFF) << 8)
                    | (outgoing[position + 9] & 0xFF);
            if (type == 41) {
                int udpSize = ((outgoing[position + 2] & 0xFF) << 8)
                        | (outgoing[position + 3] & 0xFF);
                if (udpSize > maxUdpSize) {
                    outgoing[position + 2] = (byte) (maxUdpSize >> 8);
                    outgoing[position + 3] = (byte) maxUdpSize;
                }
            }
            position += 10 + dataLength;
            if (position > outgoing.length) return outgoing;
        }
        return outgoing;
    }
    private DatagramSocket openDnsSocket(DnsUpstream candidate) {
        if (candidate.dns instanceof Inet6Address) {
            try {
                DatagramChannel channel = DatagramChannel.open(StandardProtocolFamily.INET6);
                return channel.socket();
            } catch (Throwable e) {
                Log.w(TAG, "IPv6 indisponivel para o DNS upstream", e);
                return null;
            }
        }
        try {
            return new DatagramSocket();
        } catch (Throwable e) {
            Log.w(TAG, "Não foi possível abrir socket de DNS", e);
            return null;
        }
    }
 private byte[] buildResponsePacket(byte[] request, int ihl, int srcPort, byte[] dnsAnswer) {
        int udpLength = 8 + dnsAnswer.length;
        int totalLength = 20 + udpLength;
        if (totalLength > 65535) return null;

        byte[] packet = new byte[totalLength];
        packet[0] = 0x45;
        packet[1] = 0;
        packet[2] = (byte) (totalLength >> 8);
        packet[3] = (byte) totalLength;
        packet[4] = request[4];
        packet[5] = request[5];
        packet[6] = 0;
        packet[7] = 0;
        packet[8] = 64;
        packet[9] = 17;
        packet[10] = 0;
        packet[11] = 0;
        System.arraycopy(request, 16, packet, 12, 4);
        System.arraycopy(request, 12, packet, 16, 4);

        packet[20] = 0;
        packet[21] = 53;
        packet[22] = (byte) (srcPort >> 8);
        packet[23] = (byte) srcPort;
        packet[24] = (byte) (udpLength >> 8);
        packet[25] = (byte) udpLength;
        packet[26] = 0;
        packet[27] = 0;
        System.arraycopy(dnsAnswer, 0, packet, 28, dnsAnswer.length);

        int checksum = checksum(packet, 0, 20);
        packet[10] = (byte) (checksum >> 8);
        packet[11] = (byte) checksum;
        return packet;
    }

    private byte[] buildIpv6ResponsePacket(byte[] request, int srcPort, byte[] dnsAnswer) {
        int udpLength = 8 + dnsAnswer.length;
        if (udpLength > 65535) return null;
        byte[] packet = new byte[40 + udpLength];
        packet[0] = 0x60;
        packet[4] = (byte) (udpLength >> 8);
        packet[5] = (byte) udpLength;
        packet[6] = 17;
        packet[7] = 64;
        System.arraycopy(request, 24, packet, 8, 16);
        System.arraycopy(request, 8, packet, 24, 16);

        packet[40] = 0;
        packet[41] = 53;
        packet[42] = (byte) (srcPort >> 8);
        packet[43] = (byte) srcPort;
        packet[44] = (byte) (udpLength >> 8);
        packet[45] = (byte) udpLength;
        System.arraycopy(dnsAnswer, 0, packet, 48, dnsAnswer.length);

        // No IPv6 o checksum UDP e obrigatorio e cobre o pseudo-cabecalho.
        long sum = udpLength + 17L;
        sum += wordSum(packet, 8, 32);
        sum += wordSum(packet, 40, udpLength);
        while ((sum >> 16) != 0) {
            sum = (sum & 0xFFFF) + (sum >> 16);
        }
        int checksum = (int) (~sum & 0xFFFF);
        if (checksum == 0) checksum = 0xFFFF;
        packet[46] = (byte) (checksum >> 8);
        packet[47] = (byte) checksum;
        return packet;
    }

    private static long wordSum(byte[] data, int offset, int length) {
        long sum = 0;
        for (int i = 0; i < length; i += 2) {
            int word = (data[offset + i] & 0xFF) << 8;
            if (i + 1 < length) word |= data[offset + i + 1] & 0xFF;
            sum += word;
        }
        return sum;
    }

    private static int checksum(byte[] data, int offset, int length) {
        long sum = 0;
        for (int i = 0; i < length; i += 2) {
            int word = (data[offset + i] & 0xFF) << 8;
            if (i + 1 < length) word |= data[offset + i + 1] & 0xFF;
            sum += word;
        }
        while ((sum >> 16) != 0) {
            sum = (sum & 0xFFFF) + (sum >> 16);
        }
        return (int) (~sum & 0xFFFF);
    }

    private void maybeUpdateNotification() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastNotificationUpdate < 2000) return;
        lastNotificationUpdate = now;
        updateNotification("Protegido", "VPN local ativa");
    }

    private void updateNotification(String title, String text) {
        notifySafe(title, text);
    }

    private Notification buildNotification(String title, String text) {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent open = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, BlockerVpnService.class).setAction(ACTION_STOP);
        PendingIntent stop = PendingIntent.getService(this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        long count = blockedQueries.get();
        String countText = NumberFormat.getIntegerInstance(new Locale("pt", "BR")).format(count);
        String domainText = NumberFormat.getIntegerInstance(new Locale("pt", "BR"))
                .format(domainCount) + (domainCount == 1 ? " domínio na lista" : " domínios na lista");

        RemoteViews views = new RemoteViews(getPackageName(), R.layout.notification_snoop);
        views.setTextViewText(R.id.notif_state, title);
        views.setTextViewText(R.id.notif_detail, text);
        views.setTextViewText(R.id.notif_count, countText);
        views.setTextViewText(R.id.notif_count_label, count == 1 ? "bloqueio" : "bloqueios");
        views.setTextViewText(R.id.notif_domains, domainText);
        views.setTextColor(R.id.notif_detail, notificationDetailColor(title));
        views.setOnClickPendingIntent(R.id.notif_root, open);
        views.setOnClickPendingIntent(R.id.notif_stop, stop);
        views.setContentDescription(R.id.notif_stop, "Parar a proteção");

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            builder = new Notification.Builder(this, channelIdFor(this));
        } else {
            builder = new Notification.Builder(this);
        }
        return builder
                .setSmallIcon(R.drawable.ic_stat_shield_check)
                .setColor(Color.parseColor("#42E59B"))
                .setContentTitle(title)
                .setContentText(text)
                .setCustomContentView(views)
                .setCustomBigContentView(views)
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
    }

    /** Mantém o atalho fixo da barra coerente com o estado da proteção. */
    public static void syncShortcut(Context context) {
        try {
            if (context == null) return;
            NotificationManager manager =
                    (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            boolean visible = !isRunning() && !starting
                    && !notificationsSilent(context) && shortcutAllowed(manager);
            if (!visible) {
                manager.cancel(SHORTCUT_NOTIFICATION_ID);
                return;
            }
            manager.notify(SHORTCUT_NOTIFICATION_ID,
                    buildShortcut(context, "Toque para ativar", false));
        } catch (Throwable e) {
            Log.w(TAG, "Nao foi possivel sincronizar o atalho");
        }
    }
    /** Atalho em modo de aviso: o toque abre o app para o usuário resolver o problema. */
    public static void postShortcutAttention(Context context) {
        try {
            if (context == null) return;
            NotificationManager manager =
                    (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null || notificationsSilent(context)
                    || !shortcutAllowed(manager)) return;
            manager.notify(SHORTCUT_NOTIFICATION_ID,
                    buildShortcut(context, "Toque para abrir o app", true));
        } catch (Throwable e) {
            Log.w(TAG, "Nao foi possivel publicar o atalho de aviso");
        }
    }
    public static boolean notificationsSilent(Context context) {
        if (context == null) return false;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_NOTIF_SILENT, false);
    }

    private static boolean shortcutAllowed(NotificationManager manager) {
        if (!manager.areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = manager.getNotificationChannel(CHANNEL_SHORTCUT_ID);
            if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
                return false;
            }
        }
        return true;
    }

    private static void createShortcutChannel(NotificationManager manager) {
        if (Build.VERSION.SDK_INT < 26 || manager == null) return;
        if (manager.getNotificationChannel(CHANNEL_SHORTCUT_ID) != null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_SHORTCUT_ID,
                "Atalho da proteção", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Atalho fixo para ligar a proteção sem abrir o app.");
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
    }

    private static Notification buildShortcut(Context context, String detail, boolean openApp) {
        createShortcutChannel((NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE));

        Intent startIntent = new Intent(context, BlockerVpnService.class);
        startIntent.setAction(ACTION_START);
        PendingIntent start = PendingIntent.getForegroundService(context, 5, startIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent openIntent = new Intent(context, MainActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent open = PendingIntent.getActivity(context, 6, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        RemoteViews compact = new RemoteViews(
                context.getPackageName(), R.layout.notification_shortcut_compact);
        RemoteViews expanded = new RemoteViews(
                context.getPackageName(), R.layout.notification_shortcut);
        for (RemoteViews views : new RemoteViews[] {compact, expanded}) {
            views.setTextViewText(R.id.shortcut_detail, detail);
            views.setViewVisibility(R.id.shortcut_action, openApp ? View.GONE : View.VISIBLE);
            views.setOnClickPendingIntent(R.id.shortcut_root, openApp ? open : start);
            views.setOnClickPendingIntent(R.id.shortcut_action, start);
        }
        expanded.setTextViewText(R.id.shortcut_hint,
                openApp ? "toque para abrir o app" : "toque para ligar a proteção");

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            builder = new Notification.Builder(context, CHANNEL_SHORTCUT_ID);
        } else {
            builder = new Notification.Builder(context);
        }
        return builder
                .setSmallIcon(R.drawable.ic_stat_shield)
                .setColor(Color.parseColor("#BB8CFF"))
                .setContentTitle("Proteção desativada")
                .setContentText(detail)
                .setCustomContentView(compact)
                .setCustomBigContentView(expanded)
                .setContentIntent(openApp ? open : start)
                .setOngoing(!openApp)
                .setAutoCancel(openApp)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_STATUS)
                .build();
    }

    private static int notificationDetailColor(String title) {
        if (title.startsWith("Falha")) return Color.parseColor("#FFB3BE");
        if (title.startsWith("Iniciando") || title.startsWith("Reative")) {
            return Color.parseColor("#E4C08A");
        }
        return Color.parseColor("#9FC9AE");
    }

    private void stopVpn() {
        synchronized (lifecycleLock) {
            stopVpnLocked();
        }
    }

    private void stopVpnLocked() {
        generation++;
        stopping = true;
        running = false;
        starting = false;
        unregisterNetworkCallback();
        closeTun();
        if (reader != null) {
            reader.interrupt();
            reader = null;
        }
        if (startThread != null && startThread != Thread.currentThread()) {
            startThread.interrupt();
        }
        blockedQueries.set(0);
        totalQueries.set(0);
        startedAt = 0;
        upstreamLabel = null;
        upstreamDns = null;
        upstreamCandidates = Collections.emptyList();
        failedUpstream = null;
        failedUpstreamAt = 0;
        clearBlockedHistory();
        clearAllowedHistory();
        if (prefs != null) prefs.edit().putBoolean("running", false).apply();
        try {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } catch (Throwable ignored) {
        }
    }
    private void closeTun() {
        // Zera a sessao antes de fechar: qualquer resposta que ainda esteja
        // rodando no pool ve session != sessionNow e nao escreve no tun morto.
        Session current = session;
        session = null;
        if (current != null) {
            try {
                current.in.close();
            } catch (Throwable ignored) {
            }
            try {
                current.out.close();
            } catch (Throwable ignored) {
            }
            try {
                current.tun.close();
            } catch (Throwable ignored) {
            }
        }
        ParcelFileDescriptor pending = tun;
        tun = null;
        if (pending != null) {
            try {
                pending.close();
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void onRevoke() {
        try {
            if (prefs != null) {
                prefs.edit().putBoolean(KEY_AUTO_START, false).apply();
            }
            stopVpn();
            syncShortcut(this);
            stopSelf();
        } catch (Throwable e) {
            Log.w(TAG, "Falha ao encerrar VPN revogada");
        } finally {
            try {
                super.onRevoke();
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void onDestroy() {
        try {
            stopVpn();
        } catch (Throwable ignored) {
        }
        try {
            stopWorkers();
        } catch (Throwable ignored) {
        }
        try {
            super.onDestroy();
        } catch (Throwable ignored) {
        }
    }
    private static final class DnsUpstream {
        final Network network;
        final InetAddress dns;
        final int score;
        final boolean reinforced;

        DnsUpstream(Network network, InetAddress dns, int score, boolean reinforced) {
            this.network = network;
            this.dns = dns;
            this.score = score;
            this.reinforced = reinforced;
        }
    }

    private static final class DnsName {
        final String name;
        final int nextOffset;

        DnsName(String name, int nextOffset) {
            this.name = name;
            this.nextOffset = nextOffset;
        }
    }

    private static final class DnsQuery {
        final String name;
        final int questionEnd;
        final int type;
        final int dnsClass;

        DnsQuery(String name, int questionEnd, int type, int dnsClass) {
            this.name = name;
            this.questionEnd = questionEnd;
            this.type = type;
            this.dnsClass = dnsClass;
        }
    }
}