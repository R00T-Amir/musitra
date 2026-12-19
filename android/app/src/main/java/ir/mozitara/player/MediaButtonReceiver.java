package ir.mozitara.player;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

/** Headset / Bluetooth media buttons → PlayerService. */
public class MediaButtonReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) {
            KeyEvent event = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (event != null) {
                context.startService(new Intent(context, PlayerService.class)
                        .setAction(PlayerService.ACT_MEDIA_BUTTON)
                        .putExtra("event", event));
            }
        }
    }
}
