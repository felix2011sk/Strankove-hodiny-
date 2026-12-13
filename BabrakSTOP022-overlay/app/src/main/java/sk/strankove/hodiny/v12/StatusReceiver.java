package sk.strankove.hodiny.v12;
import android.content.*;
public class StatusReceiver extends BroadcastReceiver {
 @Override public void onReceive(Context c,Intent i){if(!"sk.strankove.hodiny.STATUS".equals(i.getAction()))return;String channel=i.getStringExtra("channel"),state=i.getStringExtra("state");if(!"WhatsApp".equals(channel)&&!"Messenger".equals(channel))return;if(!"blocked".equals(state)&&!"unblocked".equals(state)&&!"unknown".equals(state))return;c.getSharedPreferences("channel_status",0).edit().putString(channel,state).apply();}
}