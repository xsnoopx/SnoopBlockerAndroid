package com.xsnoopx.snoopblocker;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/** Reativa a VPN depois que o aparelho reinicia ou o app é atualizado. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_USER_UNLOCKED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }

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
    }
}
