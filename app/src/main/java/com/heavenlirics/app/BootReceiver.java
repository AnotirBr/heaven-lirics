package com.heavenlirics.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Projetor no modo telão: abre o Heaven Lírics sozinho quando o aparelho liga. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (!ctx.getSharedPreferences("hl", Context.MODE_PRIVATE).getBoolean("receiver", false)) return;
        try {
            Intent i = new Intent(ctx, ReceiverActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception ignored) {
        }
    }
}
