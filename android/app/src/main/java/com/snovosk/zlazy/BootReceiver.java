package com.snovosk.zlazy;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context.getSharedPreferences("config", Context.MODE_PRIVATE).getBoolean("enabled", true)) {
            context.startService(new Intent(context, EngineService.class));
        }
    }
}
