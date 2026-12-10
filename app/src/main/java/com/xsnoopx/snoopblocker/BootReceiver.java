package com.xsnoopx.snoopblocker;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

/** Reativa a VPN depois que o aparelho reinicia ou o app é atualizado. */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "SnoopBoot";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        // Somente broadcasts protegidos do sistema; outros apps não podem enviá-los.
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_USER_UNLOCKED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }

        try {
            SharedPreferences prefs = context.getSharedPreferences(
                    BlockerVpnService.PREFS_NAME, Context.MODE_PRIVATE);
            if (!prefs.getBoolean(BlockerVpnService.KEY_AUTO_START, false)) {
                // Sem VPN no boot, o atalho fixo continua na barra para religar depois.
                BlockerVpnService.syncShortcut(context);
                return;
            }

            Intent service = new Intent(context, BlockerVpnService.class);
            service.setAction(BlockerVpnService.ACTION_START);
            service.putExtra(BlockerVpnService.EXTRA_FROM_BOOT, true);
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(service);
            } else {
                context.startService(service);
            }
        } catch (RuntimeException e) {
            // Boot/atualização nunca deve derrubar o processo por restrição de
            // serviço em segundo plano ou estado ainda bloqueado do aparelho.
            Log.w(TAG, "Não foi possível reativar a proteção no boot", e);
            try {
                BlockerVpnService.syncShortcut(context);
            } catch (RuntimeException ignored) {
            }
        }
    }
}
