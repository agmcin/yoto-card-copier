package io.github.agmcin.cardcopier;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.MifareUltralight;
import android.nfc.tech.Ndef;
import android.nfc.tech.NdefFormatable;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.util.Arrays;

/**
 * Two buttons: Read a Make Your Own card, then Write its link to blank cards.
 * Blank MIFARE Ultralight / NTAG cards that have never been formatted are formatted automatically.
 */
public class MainActivity extends Activity implements NfcAdapter.ReaderCallback {

    private enum Mode { IDLE, READ, WRITE }

    private static final int ORANGE = 0xFFFF5A1F, BLUE = 0xFF1F7AFF, GREEN = 0xFF12A150, RED = 0xFFD92D20;

    private volatile Mode mode = Mode.IDLE;
    private NfcAdapter nfc;
    private SharedPreferences prefs;
    private String link;
    private TextView status, saved;
    private Button readBtn, writeBtn;
    private int ink, muted, bg;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        nfc = NfcAdapter.getDefaultAdapter(this);
        prefs = getSharedPreferences("copier", MODE_PRIVATE);
        link = prefs.getString("link", null);

        boolean dark = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        bg = dark ? 0xFF1A1210 : 0xFFFFF7F0;
        ink = dark ? 0xFFFBEEE6 : 0xFF2A1A12;
        muted = dark ? 0xFFBBA293 : 0xFF7A6458;
        getWindow().setStatusBarColor(ORANGE);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(24), dp(20), dp(24));
        col.setBackgroundColor(bg);

        TextView title = text("Card copier", 30, ink);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(title);
        col.addView(text("Copy a Make Your Own card onto blank NFC cards.", 16, muted));

        readBtn = bigButton("1. Read card\nTap your linked Yoto card", ORANGE);
        writeBtn = bigButton("2. Write to blank card\nDo as many blanks as you like", BLUE);
        col.addView(readBtn);
        col.addView(writeBtn);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setCornerRadius(dp(18));
        boxBg.setColor(dark ? 0xFF2A1D18 : Color.WHITE);
        box.setBackground(boxBg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(16);
        box.setLayoutParams(lp);
        status = text("", 20, ink);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        status.setMinHeight(dp(80));
        saved = text("", 15, muted);
        box.addView(status);
        box.addView(saved);
        col.addView(box);

        TextView help = text("Blank cards that have never been used are formatted automatically the first time you write to them. "
                + "Play the original card on the player once with Wi-Fi on so the audio downloads; copies play the same playlist.", 14, muted);
        help.setPadding(0, dp(16), 0, 0);
        col.addView(help);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setFillViewport(true);
        scroll.addView(col);
        setContentView(scroll);

        readBtn.setOnClickListener(v -> start(Mode.READ));
        writeBtn.setOnClickListener(v -> start(Mode.WRITE));
        showSaved();
        if (nfc == null) say("This phone doesn't have NFC.", RED);
        else if (link != null) say("Card saved. Tap “Write to blank card”.", ink);
        else say("Tap “Read card” to start.", ink);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (nfc == null) return;
        if (!nfc.isEnabled()) {
            say("NFC is turned off. Tap here to turn it on.", RED);
            status.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_NFC_SETTINGS)));
            return;
        }
        status.setOnClickListener(null);
        if (mode == Mode.IDLE && status.getCurrentTextColor() == RED && status.getText().toString().startsWith("NFC is turned off"))
            say(link != null ? "Card saved. Tap “Write to blank card”." : "Tap “Read card” to start.", ink);
        // Reader mode keeps other apps (and Chrome) from grabbing the card while this app is open.
        nfc.enableReaderMode(this, this,
                NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B | NfcAdapter.FLAG_READER_NFC_F
                        | NfcAdapter.FLAG_READER_NFC_V, null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (nfc != null) nfc.disableReaderMode(this);
    }

    private void start(Mode m) {
        if (nfc == null) return;
        if (m == Mode.WRITE && link == null) { say("Read a Yoto card first.", RED); return; }
        mode = m;
        say(m == Mode.READ ? "Hold your Yoto card to the back of the phone…"
                : "Hold a blank card to the back of the phone…", ink);
    }

    @Override
    public void onTagDiscovered(Tag tag) {
        Mode m = mode;
        try {
            if (m == Mode.READ) doRead(tag);
            else if (m == Mode.WRITE) doWrite(tag);
            else ui("Tap a button first, then hold the card to the phone.", ink);
        } catch (IOException e) {
            ui("Lost the card. Hold it flat on the middle of the phone's back for 2–3 seconds and try again.", RED);
        } catch (Exception e) {
            ui("Something went wrong: " + e.getMessage(), RED);
        }
    }

    // ---------- Read ----------

    private void doRead(Tag tag) throws Exception {
        Ndef ndef = Ndef.get(tag);
        NdefMessage msg = ndef != null ? ndef.getCachedNdefMessage() : null;
        String found = null;
        if (msg != null) {
            for (NdefRecord r : msg.getRecords()) {
                Uri u = r.toUri();
                if (u != null) { found = u.toString(); break; }
            }
        }
        if (found == null) {
            if (msg == null || isEmpty(msg)) {
                ui("That card is blank. It can take a copy. (Your saved card is still kept.)", GREEN);
            } else {
                ui("That card has no link on it, so there's nothing to copy.", RED);
            }
            return;
        }
        final String f = found;
        mode = Mode.IDLE;
        runOnUiThread(() -> {
            link = f;
            prefs.edit().putString("link", f).apply();
            showSaved();
            buzz(120);
            say(f.toLowerCase().contains("yoto") ? "Got it! Now tap “Write to blank card”."
                    : "Read it, but it doesn't look like a Yoto card. You can still copy it.", GREEN);
        });
    }

    private static boolean isEmpty(NdefMessage msg) {
        for (NdefRecord r : msg.getRecords()) if (r.getTnf() != NdefRecord.TNF_EMPTY) return false;
        return true;
    }

    // ---------- Write ----------

    private void doWrite(Tag tag) throws Exception {
        String l = link;
        NdefMessage msg = new NdefMessage(NdefRecord.createUri(l));
        byte[] bytes = msg.toByteArray();

        String result;
        Ndef ndef = Ndef.get(tag);
        MifareUltralight mu = MifareUltralight.get(tag);
        if (ndef != null) {
            ndef.connect();
            try {
                if (!ndef.isWritable()) { ui("That card is locked and can't be changed.", RED); return; }
                if (ndef.getMaxSize() < bytes.length) { tooSmall(ndef.getMaxSize(), bytes.length); return; }
                ndef.writeNdefMessage(msg);
            } finally { close(ndef); }
            result = "Done! That card is a copy.";
        } else if (mu != null) {
            result = writeUltralight(mu, bytes);
            if (result == null) return;
        } else {
            NdefFormatable f = NdefFormatable.get(tag);
            if (f == null) { ui("This kind of card can't be written. Use cards marked NTAG213/215 or MIFARE Ultralight.", RED); return; }
            f.connect();
            try { f.format(msg); } finally { close(f); }
            result = "Done! Formatted the blank and made a copy.";
        }
        buzzDone();
        ui(result + " Tap Write again for another blank.", GREEN);
        mode = Mode.IDLE;
    }

    /** Formats (if needed) and writes an NFC Forum Type 2 tag page by page. Returns null if it reported an error. */
    private String writeUltralight(MifareUltralight mu, byte[] ndefBytes) throws IOException {
        mu.connect();
        try {
            byte[] head = mu.readPages(0); // pages 0-3; page 3 is the Capability Container
            byte[] cc = Arrays.copyOfRange(head, 12, 16);
            boolean formatted = false;
            int dataBytes;
            if (cc[0] == 0 && cc[1] == 0 && cc[2] == 0 && cc[3] == 0) {
                int sizeByte = guessSizeByte(mu);
                // Reconnect: a refused GET_VERSION leaves some chips in a halted state.
                close(mu);
                mu.connect();
                mu.writePage(3, new byte[]{(byte) 0xE1, 0x10, (byte) sizeByte, 0x00});
                dataBytes = sizeByte * 8;
                formatted = true;
            } else if ((cc[0] & 0xFF) == 0xE1) {
                if ((cc[3] & 0x0F) != 0) { ui("That card is locked and can't be changed.", RED); return null; }
                dataBytes = (cc[2] & 0xFF) * 8;
            } else {
                ui("That card has an unexpected format and can't be written safely.", RED);
                return null;
            }

            // NDEF message TLV, then a terminator TLV if there's room.
            int len = ndefBytes.length;
            byte[] tlvHead = len < 0xFF ? new byte[]{0x03, (byte) len}
                    : new byte[]{0x03, (byte) 0xFF, (byte) (len >> 8), (byte) len};
            int needed = tlvHead.length + len;
            if (needed > dataBytes) { tooSmall(dataBytes, needed); return null; }
            boolean term = needed < dataBytes;
            int total = needed + (term ? 1 : 0);
            byte[] data = new byte[(total + 3) / 4 * 4];
            System.arraycopy(tlvHead, 0, data, 0, tlvHead.length);
            System.arraycopy(ndefBytes, 0, data, tlvHead.length, len);
            if (term) data[needed] = (byte) 0xFE;

            for (int i = 0; i < data.length; i += 4) mu.writePage(4 + i / 4, Arrays.copyOfRange(data, i, i + 4));

            // Read back to check.
            for (int i = 0; i < data.length; i += 16) {
                byte[] got = mu.readPages(4 + i / 4);
                for (int j = 0; j < 16 && i + j < data.length; j++) {
                    if (got[j] != data[i + j]) { ui("The card didn't save properly. Try again.", RED); return null; }
                }
            }
            return formatted ? "Done! Formatted the blank and made a copy." : "Done! That card is a copy.";
        } finally {
            close(mu);
        }
    }

    /** NDEF data-area size in 8-byte units, from the chip's GET_VERSION answer. */
    private static int guessSizeByte(MifareUltralight mu) {
        try {
            byte[] v = mu.transceive(new byte[]{0x60});
            if (v != null && v.length >= 7) {
                switch (v[6] & 0xFF) {
                    case 0x0B: return 0x06; // Ultralight EV1 MF0UL11: 48 bytes
                    case 0x0E: return 0x10; // Ultralight EV1 MF0UL21: 128 bytes
                    case 0x0F: return 0x12; // NTAG213: 144 bytes
                    case 0x11: return 0x3E; // NTAG215: 496 bytes
                    case 0x13: return 0x6D; // NTAG216: 872 bytes
                }
            }
        } catch (Exception ignored) { }
        return mu.getType() == MifareUltralight.TYPE_ULTRALIGHT_C ? 0x12 : 0x06;
    }

    private void tooSmall(int have, int need) {
        ui("That card is too small for this link (" + have + " bytes, needs " + need
                + "). Cards marked NTAG215 have plenty of room.", RED);
    }

    // ---------- UI helpers ----------

    private void showSaved() {
        saved.setText(link == null ? "" : "Ready to copy: " + link);
        writeBtn.setAlpha(link == null ? 0.45f : 1f);
    }

    private void ui(String s, int color) { runOnUiThread(() -> { say(s, color); if (color == RED) buzz(60); }); }

    private void say(String s, int color) { status.setText(s); status.setTextColor(color); }

    private void buzz(long ms) {
        try {
            Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v == null) return;
            if (android.os.Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
            else v.vibrate(ms);
        } catch (Exception ignored) { }
    }

    private void buzzDone() { buzz(250); }

    private static void close(java.io.Closeable c) { try { c.close(); } catch (Exception ignored) { } }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    private Button bigButton(String label, int color) {
        Button btn = new Button(this);
        btn.setAllCaps(false);
        String[] parts = label.split("\n");
        android.text.SpannableString ss = new android.text.SpannableString(label);
        ss.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, parts[0].length(), 0);
        ss.setSpan(new android.text.style.RelativeSizeSpan(0.62f), parts[0].length(), label.length(), 0);
        btn.setText(ss);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        btn.setTextColor(Color.WHITE);
        btn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        btn.setPadding(dp(22), dp(14), dp(22), dp(14));
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(22));
        d.setColor(color);
        btn.setBackground(d);
        btn.setStateListAnimator(null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(110));
        lp.topMargin = dp(16);
        btn.setLayoutParams(lp);
        return btn;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
