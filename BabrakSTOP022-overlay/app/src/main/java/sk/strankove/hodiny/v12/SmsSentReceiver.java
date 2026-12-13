package sk.strankove.hodiny.v12;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

public class SmsSentReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        long attempt = intent.getLongExtra("attempt", 0L);
        int total = intent.getIntExtra("part_count", 1);
        SharedPreferences limits = context.getSharedPreferences("sms_limits", Context.MODE_PRIVATE);
        synchronized (SmsSentReceiver.class) {
            String prefix = "pending_" + attempt;
            int received = limits.getInt(prefix + "_received", 0) + 1;
            boolean failed = limits.getBoolean(prefix + "_failed", false) || getResultCode() != Activity.RESULT_OK;
            SharedPreferences.Editor edit = limits.edit().putInt(prefix + "_received", received)
                    .putBoolean(prefix + "_failed", failed);

            if (received >= total) {
                String date = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
                        .format(new java.util.Date());
                if (failed) {
                    if (date.equals(limits.getString("day", ""))) {
                        edit.putInt("count", Math.max(0, limits.getInt("count", 0) - 1));
                    }
                    if (limits.getLong("last_attempt", 0L) == attempt) {
                        edit.putLong("last_attempt", limits.getLong("last_success", 0L));
                    }
                    String message = intent.getBooleanExtra("noDefault", false)
                            ? "Chyba: vyberte SIM na SMS v nastaveniach telefónu."
                            : "SMS sa nepodarilo odoslať. Skontrolujte SIM, signál a povolenie SMS.";
                    context.getSharedPreferences("rules", Context.MODE_PRIVATE).edit()
                            .putString("sms_status", message).apply();
                } else {
                    edit.putLong("last_success", attempt);
                    context.getSharedPreferences("rules", Context.MODE_PRIVATE).edit()
                            .putString("sms_status", "Automatická SMS bola odoslaná.").apply();
                }
                edit.remove(prefix + "_received").remove(prefix + "_failed");
            }
            edit.commit();
        }
    }
}
