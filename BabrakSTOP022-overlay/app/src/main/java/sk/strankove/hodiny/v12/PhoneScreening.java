package sk.strankove.hodiny.v12;

import android.Manifest;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.telecom.Call;
import android.telecom.CallScreeningService;
import android.telephony.PhoneNumberUtils;
import android.telephony.SmsManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

public class PhoneScreening extends CallScreeningService {
    static final String DEFAULT_SMS = "🔴 Ľutujeme, momentálne je mimo stránkových hodín.";
    static final long MIN_SMS_INTERVAL_MS = 3L * 60L * 60L * 1000L;
    static final int MAX_SMS_PER_DAY = 2;
    private static final String RATE_PREFS = "sms_limits";

    static String normalized(String s) {
        String n = PhoneNumberUtils.normalizeNumber(s);
        if (n.startsWith("00")) n = "+" + n.substring(2);
        String e = PhoneNumberUtils.formatNumberToE164(n, "SK");
        return e == null ? n : e;
    }

    static boolean open(SharedPreferences p, Calendar c) {
        int d = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7;
        int m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        int f = p.getInt("from" + d, 960), t = p.getInt("to" + d, 1080);
        if (p.getBoolean("day" + d, true) && ((f < t && m >= f && m < t) || (f > t && m >= f))) return true;
        int prev = (d + 6) % 7;
        f = p.getInt("from" + prev, 960); t = p.getInt("to" + prev, 1080);
        return p.getBoolean("day" + prev, true) && f > t && m < t;
    }

    private static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
    }

    private boolean reserveSmsSlot(long now) {
        SharedPreferences p = getSharedPreferences(RATE_PREFS, MODE_PRIVATE);
        synchronized (PhoneScreening.class) {
            String date = today();
            int count = date.equals(p.getString("day", "")) ? p.getInt("count", 0) : 0;
            long last = p.getLong("last_attempt", 0L);
            if (count >= MAX_SMS_PER_DAY) {
                setSmsStatus("Limit dosiahnutý: najviac 2 SMS za deň.");
                return false;
            }
            if (last > 0 && now >= last && now - last < MIN_SMS_INTERVAL_MS) {
                setSmsStatus("Ďalšiu SMS možno poslať najskôr po 3 hodinách.");
                return false;
            }
            boolean saved = p.edit().putString("day", date).putInt("count", count + 1)
                    .putLong("last_attempt", now).commit();
            if (!saved) {
                setSmsStatus("Chyba: nepodarilo sa uložiť denný limit SMS.");
                return false;
            }
            return true;
        }
    }

    private void rollbackSmsSlot(long attempt) {
        SharedPreferences p = getSharedPreferences(RATE_PREFS, MODE_PRIVATE);
        synchronized (PhoneScreening.class) {
            String date = today();
            SharedPreferences.Editor e = p.edit();
            if (date.equals(p.getString("day", ""))) e.putInt("count", Math.max(0, p.getInt("count", 0) - 1));
            if (p.getLong("last_attempt", 0L) == attempt) e.putLong("last_attempt", p.getLong("last_success", 0L));
            e.commit();
        }
    }

    private void setSmsStatus(String status) {
        getSharedPreferences("rules", MODE_PRIVATE).edit().putString("sms_status", status).apply();
    }

    private void sendAutomaticSms(String number, String message) {
        if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            setSmsStatus("Chyba: povoľte aplikácii odosielanie SMS.");
            return;
        }
        long attempt = System.currentTimeMillis();
        if (!reserveSmsSlot(attempt)) return;
        try {
            SmsManager manager = getSystemService(SmsManager.class);
            if (manager == null) throw new IllegalStateException("SMS služby nie sú dostupné.");
            ArrayList<String> parts = manager.divideMessage(message);
            Intent base = new Intent(this, SmsSentReceiver.class);
            base.putExtra("attempt", attempt);
            base.putExtra("part_count", parts.size());
            SharedPreferences limits = getSharedPreferences(RATE_PREFS, MODE_PRIVATE);
            limits.edit().putInt("pending_" + attempt + "_received", 0)
                    .putBoolean("pending_" + attempt + "_failed", false).commit();
            ArrayList<PendingIntent> callbacks = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                Intent part = new Intent(base).putExtra("part_index", i);
                int requestCode = (int) (attempt & 0x7fffffff) + i;
                callbacks.add(PendingIntent.getBroadcast(this, requestCode, part,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            }
            setSmsStatus("Automatická SMS sa odosiela.");
            if (parts.size() > 1) manager.sendMultipartTextMessage(number, null, parts, callbacks, null);
            else manager.sendTextMessage(number, null, message, callbacks.get(0), null);
        } catch (Exception e) {
            rollbackSmsSlot(attempt);
            setSmsStatus("Chyba pri odosielaní SMS. Skontrolujte SIM a povolenie SMS.");
            Log.w("STOP BABRAK", "SMS sa nepodarilo odoslať", e);
        }
    }

    @Override
    public void onScreenCall(Call.Details d) {
        if (d.getCallDirection() != Call.Details.DIRECTION_INCOMING) return;
        String number = d.getHandle() == null ? "" : normalized(d.getHandle().getSchemeSpecificPart());
        SharedPreferences selected = getSharedPreferences("rules", MODE_PRIVATE);
        boolean reject = false;
        for (String profile : new String[]{"rules", "rules2", "rules3"}) {
            SharedPreferences candidate = getSharedPreferences(profile, MODE_PRIVATE);
            String target = normalized(candidate.getString("phone", ""));
            if (candidate.getBoolean("enabled", false) && !target.isEmpty() && target.equals(number)) {
                selected = candidate;
                reject = !open(selected, Calendar.getInstance());
                break;
            }
        }
        CallResponse.Builder response = new CallResponse.Builder();
        if (reject) response.setDisallowCall(true).setRejectCall(true).setSkipCallLog(false).setSkipNotification(true);
        respondToCall(d, response.build());

        if (reject && selected.getBoolean("sms", true)) {
            String message = selected.getString("sms_text", DEFAULT_SMS).trim();
            if (message.isEmpty()) message = DEFAULT_SMS;
            sendAutomaticSms(number, message);
        }
    }
}
