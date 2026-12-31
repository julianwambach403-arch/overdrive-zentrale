package app.overdrive.zentrale;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.Uri;
import android.os.*;
import android.speech.tts.TextToSpeech;
import android.view.*;
import android.webkit.*;
import android.widget.ArrayAdapter;
import android.widget.Toast;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONObject;

/** Zeigt die Web-App aus den Assets und gibt ihr Bluetooth, Sprache und Dateien. Kein Lambda, damit dx reicht. */
@SuppressWarnings({"deprecation", "MissingPermission"})
public class MainActivity extends Activity {
    static final String HOST = "appassets.androidplatform.net", START = "https://" + HOST + "/index.html";
    static final UUID SVC = UUID.fromString("be15beef-6186-407e-8381-0bd89c4d8df4");
    static final UUID RX = UUID.fromString("be15bee0-6186-407e-8381-0bd89c4d8df4");
    static final UUID TX = UUID.fromString("be15bee1-6186-407e-8381-0bd89c4d8df4");
    static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    static final int PERM = 1, BT_ON = 2, SAVE = 3, OPEN = 4;

    final Handler ui = new Handler(Looper.getMainLooper());
    final Map<String, Link> links = new HashMap<>();
    WebView web;
    BluetoothAdapter bt;
    TextToSpeech tts;
    boolean ttsOk;
    int scanId;
    ScanCallback scanning;
    AlertDialog dialog;
    String saveText;
    ValueCallback<Uri[]> picker;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        BluetoothManager m = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        bt = m == null ? null : m.getAdapter();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams p = getWindow().getAttributes();
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(p);
        }
        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            public void onInit(int s) { if (s == TextToSpeech.SUCCESS && tts != null) { ttsOk = tts.setLanguage(Locale.GERMANY) >= 0; } }
        });
        web = new WebView(this);
        web.setBackgroundColor(0xFF26323D);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Bridge(), "ODNative");
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (picker != null) picker.onReceiveValue(null);
                picker = cb;
                try {
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), OPEN);
                } catch (ActivityNotFoundException e) { picker = null; toast("Keine Dateiauswahl gefunden"); return false; }
                return true;
            }
        });
        setContentView(web);
        web.requestFocus();
        web.loadUrl(START);
    }

    /** Liefert die Dateien der App aus den Assets unter einer sicheren Adresse aus. */
    class Client extends WebViewClient {
        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (!HOST.equals(u.getHost())) return null;
            String p = u.getPath();
            if (p == null || p.equals("/")) p = "/index.html";
            Map<String, String> h = new HashMap<>();
            h.put("Cache-Control", "no-cache");
            try {
                InputStream in = getAssets().open("www" + p);
                String t = mime(p);
                return new WebResourceResponse(t, t.startsWith("text/") ? "utf-8" : null, 200, "OK", h, in);
            } catch (IOException e) {
                return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", h, new ByteArrayInputStream(new byte[0]));
            }
        }
        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            if (HOST.equals(r.getUrl().getHost())) return false;
            try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (ActivityNotFoundException e) { }
            return true;
        }
        @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            closeAll();
            recreate();
            return true;
        }
    }
    static String mime(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js")) return "text/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".mp3")) return "audio/mpeg";
        if (p.endsWith(".woff2")) return "font/woff2";
        return "text/plain";
    }

    /* ---------- Aufrufe aus der Web-App (kommen auf einem eigenen Thread) ---------- */
    class Bridge {
        @JavascriptInterface public void scan(final int id) { ui.post(new Runnable() { public void run() { startScan(id); } }); }
        @JavascriptInterface public void connect(final String a, final int id) { ui.post(new Runnable() { public void run() {
            Link o = links.get(a);
            if (o != null) o.close();
            if (bt == null || !bt.isEnabled()) { done(id, false, "Bluetooth ist aus"); return; }
            Link l = new Link(a, id);
            links.put(a, l);
            l.start();
        } }); }
        @JavascriptInterface public void subscribe(final String a, final int id) { ui.post(new Runnable() { public void run() {
            Link l = links.get(a);
            if (l == null || !l.ready) done(id, false, "nicht verbunden"); else l.subscribe(id);
        } }); }
        @JavascriptInterface public void write(final String a, final String hex, final int id) { ui.post(new Runnable() { public void run() {
            Link l = links.get(a);
            if (l == null || !l.ready) done(id, false, "nicht verbunden"); else l.write(hex(hex), id, 0);
        } }); }
        @JavascriptInterface public void disconnect(final String a) { ui.post(new Runnable() { public void run() {
            Link l = links.remove(a);
            if (l != null) l.close();
        } }); }
        @JavascriptInterface public void speak(String t, float rate) { if (ttsOk) { tts.setSpeechRate(rate); tts.speak(t, TextToSpeech.QUEUE_ADD, null, "od"); } }
        @JavascriptInterface public void hush() { if (ttsOk) tts.stop(); }
        @JavascriptInterface public void copy(final String t) { ui.post(new Runnable() { public void run() {
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Overdrive", t));
        } }); }
        @JavascriptInterface public void saveFile(final String name, final String text) { ui.post(new Runnable() { public void run() {
            saveText = text;
            try {
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, name), SAVE);
            } catch (ActivityNotFoundException e) { toast("Speichern geht auf diesem Gerät nicht"); }
        } }); }
    }
    void js(final String code) { ui.post(new Runnable() { public void run() { if (web != null) web.evaluateJavascript(code, null); } }); }
    void done(int id, boolean ok, String v) { js("__odDone(" + id + "," + ok + "," + JSONObject.quote(v == null ? "" : v) + ")"); }
    void toast(String t) { Toast.makeText(this, t, Toast.LENGTH_LONG).show(); }

    static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString();
    }

    /* ---------- Autos suchen ---------- */
    String[] perms() {
        return Build.VERSION.SDK_INT >= 31 ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}
            : new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }
    void failScan(String why) { int id = scanId; scanId = 0; if (id != 0) done(id, false, why); }

    void startScan(int id) {
        failScan("abgebrochen");
        scanId = id;
        if (bt == null) { failScan("Dieses Gerät hat kein Bluetooth"); return; }
        for (String p : perms()) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) { requestPermissions(perms(), PERM); return; }
        if (!bt.isEnabled()) { startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), BT_ON); return; }
        if (Build.VERSION.SDK_INT >= 28 && Build.VERSION.SDK_INT < 31 && !((LocationManager) getSystemService(LOCATION_SERVICE)).isLocationEnabled())
            toast("Findet sich kein Auto, bitte den Standort einschalten. Android braucht ihn für die Bluetooth-Suche.");
        final BluetoothLeScanner sc = bt.getBluetoothLeScanner();
        if (sc == null) { failScan("Bluetooth ist aus"); return; }

        final List<String> ids = new ArrayList<>();
        final ArrayAdapter<String> list = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1);
        scanning = new ScanCallback() {
            @Override public void onScanResult(int t, ScanResult r) {
                String a = r.getDevice().getAddress();
                if (dialog == null || ids.contains(a)) return;
                Link l = links.get(a);
                if (l != null && l.ready) return;
                ids.add(a);
                list.add(model(r.getScanRecord()) + "  (" + a.substring(a.length() - 5) + ")");
                dialog.setTitle("Auto auswählen");
            }
            @Override public void onScanFailed(int e) { stopScan(); if (dialog != null) dialog.dismiss(); failScan("Suche fehlgeschlagen (" + e + ")"); }
        };
        dialog = new AlertDialog.Builder(this).setTitle("Suche Autos … Auto einschalten")
            .setAdapter(list, new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int i) {
                int q = scanId;
                scanId = 0;
                done(q, true, "{\"id\":" + JSONObject.quote(ids.get(i)) + ",\"name\":" + JSONObject.quote(list.getItem(i)) + "}");
            } })
            .setNegativeButton("Abbrechen", null).create();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() { public void onDismiss(DialogInterface d) {
            stopScan(); dialog = null; failScan("abgebrochen"); immersive();
        } });
        dialog.show();
        try {
            sc.startScan(Collections.singletonList(new ScanFilter.Builder().setServiceUuid(new ParcelUuid(SVC)).build()),
                new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanning);
        } catch (RuntimeException e) { dialog.dismiss(); }
    }
    void stopScan() {
        ScanCallback c = scanning;
        scanning = null;
        if (c != null) try { BluetoothLeScanner s = bt.getBluetoothLeScanner(); if (s != null) s.stopScan(c); } catch (RuntimeException e) { }
    }
    /** Modell steht in den Herstellerdaten: BE EF, reserviert, Modell, Kennung. Unbekannt bleibt „Auto“. */
    static String model(ScanRecord r) {
        byte[] d = r == null ? null : r.getManufacturerSpecificData(0xEFBE);
        if (d != null && d.length > 1) switch (d[1]) {
            case 8: return "Groundshock";
            case 9: return "Skull";
            case 10: return "Thermo";
            case 11: return "Nuke";
            case 12: return "Guardian";
            case 14: return "Bigbang";
            case 15: return "Freewheel";
            case 16: return "X52";
            case 17: return "X52 Ice";
        }
        return "Auto";
    }

    /* ---------- Verbindung zu einem Auto. Alles läuft auf dem Haupt-Thread ---------- */
    class Link extends BluetoothGattCallback {
        final String addr;
        int connId, subId, writeId, tries;
        BluetoothGatt gatt;
        BluetoothGattCharacteristic tx, rx;
        boolean ready, closed;
        final Runnable timeout = new Runnable() { public void run() { again("Zeit abgelaufen"); } };
        Link(String a, int id) { addr = a; connId = id; }

        void start() {
            tries++;
            ui.postDelayed(timeout, 7000);
            try { gatt = bt.getRemoteDevice(addr).connectGatt(MainActivity.this, false, this, BluetoothDevice.TRANSPORT_LE); }
            catch (RuntimeException e) { gatt = null; }
            if (gatt == null) { ui.removeCallbacks(timeout); again("Verbindung nicht möglich"); }
        }
        /** Android bricht den ersten Versuch oft ab (Fehler 133), darum bis zu drei. */
        void again(String why) {
            ui.removeCallbacks(timeout);
            drop();
            if (closed || ready) return;
            if (tries < 3) ui.postDelayed(new Runnable() { public void run() { if (!closed) start(); } }, 400);
            else { closed = true; if (links.get(addr) == this) links.remove(addr); answer(false, why); }
        }
        void answer(boolean ok, String v) { int i = connId; connId = 0; if (i != 0) done(i, ok, v); }
        void drop() { BluetoothGatt g = gatt; gatt = null; if (g != null) try { g.disconnect(); g.close(); } catch (RuntimeException e) { } }
        void close() {
            closed = true;
            ready = false;
            ui.removeCallbacks(timeout);
            drop();
            answer(false, "getrennt");
        }
        void subscribe(int id) {
            subId = id;
            BluetoothGattDescriptor d = rx.getDescriptor(CCCD);
            boolean ok = gatt.setCharacteristicNotification(rx, true) && d != null;
            if (ok) { d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE); ok = gatt.writeDescriptor(d); }
            if (!ok) { subId = 0; done(id, false, "Auto antwortet nicht"); }
        }
        void write(final byte[] b, final int id, final int n) {
            if (!ready) { done(id, false, "nicht verbunden"); return; }
            if (writeId == 0) {
                tx.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                tx.setValue(b);
                if (gatt.writeCharacteristic(tx)) {
                    writeId = id;
                    ui.postDelayed(new Runnable() { public void run() { if (writeId == id) { writeId = 0; done(id, true, ""); } } }, 500);
                    return;
                }
            }
            if (n > 60) done(id, false, "Auto antwortet nicht");
            else ui.postDelayed(new Runnable() { public void run() { write(b, id, n + 1); } }, 10);
        }

        @Override public void onConnectionStateChange(final BluetoothGatt g, final int status, final int state) { ui.post(new Runnable() { public void run() {
            if (g != gatt) return;
            if (state == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) { if (!g.discoverServices()) again("Auto antwortet nicht"); }
            else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                if (!ready) { again("Auto nicht erreichbar"); return; }
                close();
                if (links.get(addr) == Link.this) links.remove(addr);
                js("__odGone(" + JSONObject.quote(addr) + ")");
            }
        } }); }
        @Override public void onServicesDiscovered(final BluetoothGatt g, int status) { ui.post(new Runnable() { public void run() {
            if (g != gatt || ready) return;
            BluetoothGattService s = g.getService(SVC);
            if (s != null) { tx = s.getCharacteristic(TX); rx = s.getCharacteristic(RX); }
            if (tx == null || rx == null) { again("Das ist kein Overdrive-Auto"); return; }
            ui.removeCallbacks(timeout);
            ready = true;
            g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);
            answer(true, "");
        } }); }
        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, final int status) { ui.post(new Runnable() { public void run() {
            int i = subId;
            subId = 0;
            if (i != 0) done(i, status == BluetoothGatt.GATT_SUCCESS, "Auto antwortet nicht");
        } }); }
        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) { ui.post(new Runnable() { public void run() {
            int i = writeId;
            writeId = 0;
            if (i != 0) done(i, true, "");
        } }); }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] v = c.getValue();
            if (v != null) js("__odData(" + JSONObject.quote(addr) + ",'" + hex(v) + "')");
        }
        /** Tempo 0, damit kein Auto weiterfährt, wenn die App zugeht. */
        void halt() {
            if (!ready) return;
            tx.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
            tx.setValue(new byte[]{6, 0x24, 0, 0, (byte) 0xC4, 9, 0});
            gatt.writeCharacteristic(tx);
        }
    }
    void closeAll() {
        final List<Link> all = new ArrayList<>(links.values());
        links.clear();
        for (Link l : all) try { l.halt(); } catch (RuntimeException e) { }
        ui.postDelayed(new Runnable() { public void run() { for (Link l : all) l.close(); } }, 300);
    }

    /* ---------- Android-Ereignisse ---------- */
    @Override public void onRequestPermissionsResult(int q, String[] p, int[] r) {
        if (q != PERM || scanId == 0) return;
        boolean ok = r.length > 0;
        for (int x : r) ok &= x == PackageManager.PERMISSION_GRANTED;
        if (ok) { int id = scanId; scanId = 0; startScan(id); }
        else failScan("Bitte in den Android-Einstellungen Bluetooth („Geräte in der Nähe“) für die App erlauben");
    }
    @Override protected void onActivityResult(int q, int r, Intent i) {
        Uri u = r == RESULT_OK && i != null ? i.getData() : null;
        if (q == BT_ON && scanId != 0) {
            if (r == RESULT_OK) { int id = scanId; scanId = 0; startScan(id); } else failScan("Bluetooth ist aus");
        } else if (q == OPEN && picker != null) {
            picker.onReceiveValue(u == null ? null : new Uri[]{u});
            picker = null;
        } else if (q == SAVE) {
            if (u != null && saveText != null) try (OutputStream o = getContentResolver().openOutputStream(u)) {
                o.write(saveText.getBytes(StandardCharsets.UTF_8));
                toast("Gespeichert");
            } catch (IOException | RuntimeException e) { toast("Speichern hat nicht geklappt"); }
            saveText = null;
        }
    }
    /** Controller-Tasten gehen nur an die Seite. Sonst macht Android aus B „Zurück“. */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        boolean used = super.dispatchKeyEvent(e);
        return used || KeyEvent.isGamepadButton(e.getKeyCode());
    }
    void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }
    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) immersive(); }
    @Override protected void onPause() { super.onPause(); web.onPause(); if (ttsOk) tts.stop(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); }
    @Override public void onBackPressed() {
        new AlertDialog.Builder(this).setTitle("App beenden?").setMessage("Alle Autos halten an.")
            .setPositiveButton("Beenden", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { finish(); } })
            .setNegativeButton("Weiterfahren", null).show();
    }
    @Override protected void onDestroy() {
        stopScan();
        closeAll();
        if (tts != null) { tts.shutdown(); tts = null; ttsOk = false; }
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}
