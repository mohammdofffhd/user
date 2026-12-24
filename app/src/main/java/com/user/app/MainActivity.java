package com.user.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int DARK = Color.rgb(7, 12, 17);
    private static final int PANEL = 0xE815202A;
    private static final int BLUE = Color.rgb(20, 144, 222);
    private static final int BAR_BLUE = Color.rgb(0, 126, 190);
    private static final int GREEN = Color.rgb(0, 190, 91);
    private static final int RED = Color.rgb(207, 42, 46);
    private static final int PURPLE = Color.rgb(108, 29, 151);
    private static final int TEXT = Color.rgb(247, 249, 251);
    private static final int MUTED = Color.rgb(185, 198, 209);
    private static final String PREFS = "user_app_state";
    private static final String PAIR_PATH = "/pair";
    private static final String CHECK_PATH = "/check";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final ArrayList<Candidate> candidates = new ArrayList<>();
    private final Random random = new Random();

    private SharedPreferences prefs;
    private EditText serverInput, phoneInput, candidateInput, amountInput, durationInput, delayInput;
    private TextView codeView, statusView, timerView, progressView, selectedView, countsView;
    private LinearLayout resultList;
    private Button pairButton, checkButton, sessionButton;
    private String pairingCode = "";
    private int selectedType = 0;
    private int selectedIndex = -1;
    private boolean sessionRunning = false;
    private long remainingMs = 0L;
    private long lastCheckAt = 0L;
    private Runnable timerRunnable;

    private static class Candidate {
        String name;
        String status;
        Candidate(String name, String status) {
            this.name = name;
            this.status = status;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        loadState();
        getWindow().setStatusBarColor(BAR_BLUE);
        getWindow().setNavigationBarColor(DARK);
        buildScreen();
        refreshResults();
        updateTimerText();
    }

    @Override
    protected void onPause() {
        pauseSession(false);
        saveState();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        network.shutdownNow();
        saveState();
        super.onDestroy();
    }

    private void buildScreen() {
        FrameLayout frame = new FrameLayout(this);
        ImageView background = new ImageView(this);
        background.setImageResource(com.user.app.R.drawable.moon_background);
        background.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(background, new FrameLayout.LayoutParams(-1, -1));

        View shade = new View(this);
        shade.setBackgroundColor(0xA8000000);
        frame.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        page.setPadding(dp(14), dp(12), dp(14), dp(26));

        LinearLayout appBar = new LinearLayout(this);
        appBar.setOrientation(LinearLayout.HORIZONTAL);
        appBar.setGravity(Gravity.CENTER_VERTICAL);
        appBar.setPadding(dp(12), dp(10), dp(12), dp(10));
        appBar.setBackgroundColor(BAR_BLUE);

        ImageView icon = new ImageView(this);
        icon.setImageResource(com.user.app.R.drawable.user_icon);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        appBar.addView(icon, iconLp);

        TextView appTitle = text("يوزرات واتساب · USER", 18, Color.WHITE, true);
        appTitle.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, -2, 1f);
        titleLp.setMargins(dp(10), 0, 0, 0);
        appBar.addView(appTitle, titleLp);
        Button settings = smallButton("⚙", 0xFF075E96);
        appBar.addView(settings, new LinearLayout.LayoutParams(dp(48), dp(42)));
        settings.setOnClickListener(v -> showSettingsDialog());

        page.addView(appBar, matchWrap());
        addSpace(page, 12);

        LinearLayout intro = card();
        Button help = button("شرح طريقة الاستخدام", PURPLE);
        intro.addView(help, matchWrap());
        help.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("طريقة استخدام USER")
                .setMessage("1) أدخل عنوان السيرفر الذي جهّزه مالك الخدمة.\n2) أدخل رقمك الدولي واضغط «تنصيب» لطلب كود الربط من السيرفر.\n3) انسخ الكود وأكمل الربط من واتساب ← الأجهزة المرتبطة ← ربط جهاز ← ربط برقم الهاتف.\n4) اختر نمط الأسماء لتوليد قائمة مرشّحات محلية، ثم اختر اسمًا واحدًا واضغط «فحص الاسم» لإرسال طلب واحد للسيرفر.\n5) النتائج والتقدم تُحفظ على هذا الجهاز.\n\nمهم: التطبيق وحده لا يشغّل السيرفر. يجب أن يوفر السيرفر مساري /pair و/check وأن يعزل بيانات كل مستخدم عن الآخرين.")
                .setPositiveButton("فهمت", null).show());

        TextView logoTitle = text("USER", 30, GREEN, true);
        logoTitle.setGravity(Gravity.CENTER);
        intro.addView(logoTitle, matchWrap());
        TextView subTitle = text("فاحص يوزرات واتساب", 20, TEXT, true);
        subTitle.setGravity(Gravity.CENTER);
        intro.addView(subTitle, matchWrap());
        addSpace(intro, 10);

        serverInput = edit(prefs.getString("server", ""), "https://عنوان-السيرفر");
        serverInput.setSingleLine(true);
        serverInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        intro.addView(label("عنوان السيرفر (HTTPS)"));
        intro.addView(serverInput, matchWrap());
        page.addView(intro, matchWrap());
        addSpace(page, 10);

        LinearLayout typesCard = card();
        typesCard.addView(sectionTitle("اختر شكل الاسم"));
        String[] typeLabels = {"شبه ثنائي", "شبه ثلاثي", "رباعي", "شبه رباعي", "خماسي"};
        LinearLayout rowOne = horizontalRow();
        LinearLayout rowTwo = horizontalRow();
        for (int i = 0; i < typeLabels.length; i++) {
            final int index = i;
            Button b = button(typeLabels[i], i == selectedType ? GREEN : BLUE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(54), 1f);
            lp.setMargins(dp(2), dp(2), dp(2), dp(2));
            (i < 3 ? rowOne : rowTwo).addView(b, lp);
            b.setOnClickListener(v -> {
                selectedType = index;
                for (int j = 0; j < rowOne.getChildCount(); j++) {
                    Button x = (Button) rowOne.getChildAt(j);
                    x.setBackgroundTintList(android.content.res.ColorStateList.valueOf(j == selectedType ? GREEN : BLUE));
                }
                for (int j = 0; j < rowTwo.getChildCount(); j++) {
                    Button x = (Button) rowTwo.getChildAt(j);
                    x.setBackgroundTintList(android.content.res.ColorStateList.valueOf((j + 3) == selectedType ? GREEN : BLUE));
                }
                statusView.setText("النمط المحدد: " + typeLabels[selectedType] + " — أنشئ قائمة مرشّحات للمراجعة.");
            });
        }
        typesCard.addView(rowOne, matchWrap());
        typesCard.addView(rowTwo, matchWrap());

        Button stop = button("إيقاف الجلسة", RED);
        typesCard.addView(stop, matchWrap());
        stop.setOnClickListener(v -> pauseSession(true));
        statusView = text("اختر نمطًا ثم أنشئ قائمة أسماء للمراجعة.", 14, Color.YELLOW, false);
        statusView.setPadding(dp(2), dp(10), dp(2), dp(4));
        typesCard.addView(statusView, matchWrap());
        page.addView(typesCard, matchWrap());
        addSpace(page, 10);

        LinearLayout generator = card();
        generator.addView(sectionTitle("توليد قائمة المرشّحات"));
        generator.addView(label("عدد الأسماء (1–500)"));
        amountInput = edit("100", "100");
        amountInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        generator.addView(amountInput, matchWrap());
        Button generate = button("توليد قائمة الأسماء", GREEN);
        generator.addView(generate, matchWrap());
        generate.setOnClickListener(v -> generateCandidates());
        page.addView(generator, matchWrap());
        addSpace(page, 10);

        LinearLayout session = card();
        session.addView(sectionTitle("جلسة المراجعة والتحكم"));
        session.addView(label("مدة الجلسة بالدقائق"));
        durationInput = edit("30", "30");
        durationInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        session.addView(durationInput, matchWrap());
        session.addView(label("الفاصل الأدنى بين طلبات التحقق (ثانية)"));
        delayInput = edit("5", "5");
        delayInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        session.addView(delayInput, matchWrap());
        timerView = text("الوقت المتبقي: --:--", 22, TEXT, true);
        timerView.setPadding(0, dp(8), 0, dp(2));
        session.addView(timerView, matchWrap());
        progressView = text("التقدم: 0 / 0", 14, MUTED, false);
        session.addView(progressView, matchWrap());
        sessionButton = button("بدء جلسة المراجعة", GREEN);
        session.addView(sessionButton, matchWrap());
        sessionButton.setOnClickListener(v -> {
            if (sessionRunning) pauseSession(true); else resumeSession();
        });
        page.addView(session, matchWrap());
        addSpace(page, 10);

        LinearLayout selected = card();
        selected.addView(sectionTitle("الاسم المحدد"));
        candidateInput = edit("", "اكتب اسمًا محددًا أو اختره من القائمة");
        candidateInput.setSingleLine(true);
        candidateInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        selected.addView(candidateInput, matchWrap());

        LinearLayout actionRow = horizontalRow();
        checkButton = button("فحص الاسم المحدد", GREEN);
        Button copy = button("نسخ الاسم", BLUE);
        LinearLayout.LayoutParams actionLp = new LinearLayout.LayoutParams(0, dp(52), 1f);
        actionLp.setMargins(dp(2), dp(2), dp(2), dp(2));
        actionRow.addView(checkButton, actionLp);
        actionRow.addView(copy, actionLp);
        selected.addView(actionRow, matchWrap());

        selectedView = text("لم يتم تحديد اسم بعد.", 14, MUTED, false);
        selected.addView(selectedView, matchWrap());
        countsView = text("المتاح: 0  |  المحجوز: 0  |  بانتظار المراجعة: 0", 13, MUTED, false);
        selected.addView(countsView, matchWrap());

        checkButton.setOnClickListener(v -> checkOneCandidate());
        copy.setOnClickListener(v -> copyText(candidateInput.getText().toString().trim(), "username"));
        page.addView(selected, matchWrap());
        addSpace(page, 10);

        LinearLayout pairing = card();
        pairing.addView(sectionTitle("تنصيب / كود الربط الشخصي"));
        pairing.addView(label("ضع رقم واتساب مع مفتاح الدولة"));
        phoneInput = edit(prefs.getString("phone", ""), "مثال: 9639xxxxxxxx");
        phoneInput.setSingleLine(true);
        phoneInput.setInputType(InputType.TYPE_CLASS_PHONE);
        pairing.addView(phoneInput, matchWrap());
        pairButton = button("تنصيب وطلب كود الربط", GREEN);
        pairing.addView(pairButton, matchWrap());
        codeView = text("كود الربط: ---", 18, Color.YELLOW, true);
        codeView.setGravity(Gravity.CENTER);
        codeView.setPadding(0, dp(10), 0, dp(6));
        pairing.addView(codeView, matchWrap());
        Button copyCode = button("نسخ الكود وفتح واتساب", BLUE);
        pairing.addView(copyCode, matchWrap());
        pairButton.setOnClickListener(v -> requestPairingCode());
        copyCode.setOnClickListener(v -> copyPairingCode());
        page.addView(pairing, matchWrap());
        addSpace(page, 10);

        LinearLayout results = card();
        results.addView(sectionTitle("قائمة الأسماء والنتائج"));
        Button export = button("تصدير القائمة TXT", BLUE);
        results.addView(export, matchWrap());
        export.setOnClickListener(v -> exportResults());
        resultList = new LinearLayout(this);
        resultList.setOrientation(LinearLayout.VERTICAL);
        results.addView(resultList, matchWrap());
        page.addView(results, matchWrap());
        addSpace(page, 12);

        TextView foot = text("USER · الجلسة والنتائج المحلية تخص هذا الجهاز. لا تشارك كود الربط أو بيانات الجلسة مع أي شخص.", 12, MUTED, false);
        foot.setGravity(Gravity.CENTER);
        page.addView(foot, matchWrap());

        scroll.addView(page);
        frame.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        setContentView(frame);

        serverInput.setText(prefs.getString("server", ""));
        phoneInput.setText(prefs.getString("phone", ""));
        serverInput.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) prefs.edit().putString("server", serverInput.getText().toString().trim()).apply();
        });
    }

    private void generateCandidates() {
        int count = parseInt(amountInput.getText().toString(), 100, 1, 500);
        int min, max;
        switch (selectedType) {
            case 0: min = 3; max = 3; break;
            case 1: min = 3; max = 4; break;
            case 2: min = 4; max = 4; break;
            case 3: min = 4; max = 5; break;
            default: min = 5; max = 5; break;
        }

        LinkedHashSet<String> names = new LinkedHashSet<>();
        int attempts = 0;
        while (names.size() < count && attempts < count * 100) {
            attempts++;
            int length = min == max ? min : (random.nextBoolean() ? min : max);
            names.add(makeCandidate(length));
        }

        candidates.clear();
        for (String name : names) candidates.add(new Candidate(name, "بانتظار التحقق"));
        selectedIndex = candidates.isEmpty() ? -1 : 0;
        remainingMs = 0L;
        pauseSession(false);
        if (selectedIndex >= 0) candidateInput.setText(candidates.get(0).name);
        statusView.setText("تم توليد " + candidates.size() + " اسمًا. اختر اسمًا واحدًا للتحقق منه.");
        saveState();
        refreshResults();
        updateTimerText();
    }

    private String makeCandidate(int length) {
        String letters = "abcdefghijklmnopqrstuvwxyz";
        String chars = letters + "0123456789";
        StringBuilder name = new StringBuilder();
        name.append(letters.charAt(random.nextInt(letters.length())));
        for (int i = 1; i < length; i++) name.append(chars.charAt(random.nextInt(chars.length())));
        if (length >= 4 && random.nextInt(5) == 0) {
            int position = 1 + random.nextInt(length - 1);
            name.setCharAt(position, random.nextBoolean() ? '_' : '.');
        }
        return name.toString();
    }

    private void checkOneCandidate() {
        String name = candidateInput.getText().toString().trim().toLowerCase(Locale.ROOT).replaceFirst("^@", "");
        String phone = phoneInput.getText().toString().replaceAll("[^0-9]", "");
        String base = serverInput.getText().toString().trim().replaceAll("/+$", "");

        if (phone.length() < 6) {
            toast("أدخل رقمك الدولي أولًا.");
            return;
        }
        if (!isValidUsername(name)) {
            toast("صيغة الاسم غير صحيحة. استخدم 3–35 حرفًا/رقمًا أو _ أو .");
            return;
        }
        if (!isValidServer(base)) {
            toast("أدخل عنوان سيرفر HTTPS صالحًا أولًا.");
            return;
        }
        String apiKey = prefs.getString("apiKey", "").trim();
        if (apiKey.length() < 32) {
            toast("أدخل مفتاح API من الإعدادات أولًا.");
            return;
        }
        long delay = parseInt(delayInput.getText().toString(), 5, 1, 3600) * 1000L;
        long elapsed = System.currentTimeMillis() - lastCheckAt;
        if (lastCheckAt > 0 && elapsed < delay) {
            toast("انتظر " + Math.max(1, (delay - elapsed + 999) / 1000) + " ثانية قبل الطلب التالي.");
            return;
        }
        if (!sessionRunning) {
            toast("ابدأ جلسة المراجعة أولًا.");
            return;
        }

        lastCheckAt = System.currentTimeMillis();
        checkButton.setEnabled(false);
        statusView.setText("جارٍ طلب نتيجة الاسم المحدد: @" + name);
        final String requestUrl = base + CHECK_PATH + "?phone=" + encode(phone) + "&username=" + encode(name);
        network.execute(() -> {
            String body = httpGet(requestUrl, apiKey);
            runOnUiThread(() -> {
                checkButton.setEnabled(true);
                if (body == null) {
                    statusView.setText("تعذر الاتصال بالسيرفر. تحقق من العنوان وحالة الخادم.");
                    return;
                }
                try {
                    JSONObject json = new JSONObject(body);
                    if (json.has("error")) {
                        statusView.setText("السيرفر أعاد خطأ: " + json.optString("error"));
                        return;
                    }
                    String status = json.optString("status", "");
                    boolean available = json.optBoolean("available", "available".equalsIgnoreCase(status));
                    String result = available ? "متاح حسب رد السيرفر" : "غير متاح حسب رد السيرفر";
                    upsertCandidate(name, result);
                    statusView.setText("نتيجة @" + name + ": " + result);
                    saveState();
                    refreshResults();
                } catch (Exception e) {
                    statusView.setText("رد السيرفر غير مفهوم. لم يتم حفظ نتيجة.");
                }
            });
        });
    }

    private void requestPairingCode() {
        String phone = phoneInput.getText().toString().replaceAll("[^0-9]", "");
        String base = serverInput.getText().toString().trim().replaceAll("/+$", "");
        if (phone.length() < 6) {
            toast("أدخل رقمًا دوليًا صحيحًا.");
            return;
        }
        if (!isValidServer(base)) {
            toast("أدخل عنوان سيرفر HTTPS صالحًا. لا تستخدم 127.0.0.1 للتثبيت العام.");
            return;
        }
        String apiKey = prefs.getString("apiKey", "").trim();
        if (apiKey.length() < 32) {
            toast("افتح الإعدادات وأدخل مفتاح API أولًا.");
            return;
        }

        prefs.edit().putString("phone", phone).putString("server", base).apply();
        pairButton.setEnabled(false);
        codeView.setText("جارٍ طلب كود الربط...");
        network.execute(() -> {
            String body = httpGet(base + PAIR_PATH + "?phone=" + encode(phone), apiKey);
            runOnUiThread(() -> {
                pairButton.setEnabled(true);
                if (body == null) {
                    codeView.setText("تعذر الاتصال. تأكد أن السيرفر منشور ويعمل.");
                    return;
                }
                try {
                    JSONObject json = new JSONObject(body);
                    String code = json.optString("code", "").trim();
                    if (code.isEmpty()) {
                        codeView.setText(json.optString("error", "السيرفر لم يرجع كود ربط."));
                    } else {
                        pairingCode = code;
                        codeView.setText("كود الربط: " + pairingCode + "\nاضغط «نسخ الكود وفتح واتساب»");
                        statusView.setText("وصل كود الربط من السيرفر. أكمل الربط من الأجهزة المرتبطة.");
                    }
                } catch (Exception e) {
                    codeView.setText("رد السيرفر غير مفهوم.");
                }
            });
        });
    }

    private void copyPairingCode() {
        if (pairingCode.isEmpty()) {
            toast("اطلب كود الربط أولًا.");
            return;
        }
        copyText(pairingCode, "pairing-code");
        Intent intent = getPackageManager().getLaunchIntentForPackage("com.whatsapp");
        if (intent == null) intent = getPackageManager().getLaunchIntentForPackage("com.whatsapp.w4b");
        if (intent != null) startActivity(intent);
        else toast("تم نسخ الكود. افتح واتساب يدويًا ← الأجهزة المرتبطة.");
    }

    private void resumeSession() {
        if (candidates.isEmpty()) {
            toast("ولّد قائمة أسماء أولًا.");
            return;
        }
        if (remainingMs <= 0L) {
            long minutes = parseInt(durationInput.getText().toString(), 30, 1, 1440);
            remainingMs = minutes * 60_000L;
        }
        if (timerRunnable != null) handler.removeCallbacks(timerRunnable);
        sessionRunning = true;
        sessionButton.setText("إيقاف مؤقت");
        statusView.setText("جلسة المراجعة نشطة. الفحص يتم لاسم واحد تختاره يدويًا.");
        timerRunnable = new Runnable() {
            @Override public void run() {
                if (!sessionRunning) return;
                remainingMs = Math.max(0L, remainingMs - 1000L);
                updateTimerText();
                saveState();
                if (remainingMs <= 0L) {
                    pauseSession(false);
                    statusView.setText("انتهت مدة جلسة المراجعة.");
                    sessionButton.setText("بدء جلسة جديدة");
                    return;
                }
                handler.postDelayed(this, 1000L);
            }
        };
        handler.postDelayed(timerRunnable, 1000L);
        saveState();
    }

    private void pauseSession(boolean showMessage) {
        if (timerRunnable != null) handler.removeCallbacks(timerRunnable);
        timerRunnable = null;
        boolean wasRunning = sessionRunning;
        sessionRunning = false;
        if (sessionButton != null) sessionButton.setText(remainingMs > 0L ? "استكمال الجلسة" : "بدء جلسة المراجعة");
        updateTimerText();
        saveState();
        if (showMessage && wasRunning) statusView.setText("تم إيقاف جلسة المراجعة مؤقتًا. يمكنك الاستكمال لاحقًا.");
    }

    private void updateTimerText() {
        if (timerView == null) return;
        long seconds = Math.max(0L, remainingMs / 1000L);
        timerView.setText(String.format(Locale.US, "الوقت المتبقي: %02d:%02d", seconds / 60L, seconds % 60L));
        if (sessionButton != null && !sessionRunning) {
            sessionButton.setText(remainingMs > 0L ? "استكمال الجلسة" : "بدء جلسة المراجعة");
        }
    }

    private void upsertCandidate(String name, String status) {
        for (int i = 0; i < candidates.size(); i++) {
            Candidate c = candidates.get(i);
            if (c.name.equals(name)) {
                c.status = status;
                selectedIndex = i;
                return;
            }
        }
        candidates.add(0, new Candidate(name, status));
        selectedIndex = 0;
    }

    private void refreshResults() {
        if (resultList == null) return;
        resultList.removeAllViews();
        int available = 0, unavailable = 0, pending = 0;
        for (Candidate c : candidates) {
            if (c.status.startsWith("متاح")) available++;
            else if (c.status.startsWith("غير متاح")) unavailable++;
            else pending++;
        }
        countsView.setText("المتاح: " + available + "  |  غير المتاح: " + unavailable + "  |  بانتظار المراجعة: " + pending);
        progressView.setText("التقدم: " + (available + unavailable) + " / " + candidates.size());
        int displayCount = Math.min(candidates.size(), 80);
        for (int i = 0; i < displayCount; i++) {
            final int index = i;
            Candidate c = candidates.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            row.setBackground(makeBackground(i % 2 == 0 ? 0xB516222D : 0xA90B1219, 0x553A5367, 8));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
            rowLp.setMargins(0, dp(2), 0, dp(2));

            TextView name = text("@" + c.name, 16, TEXT, true);
            name.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));

            int statusColor = c.status.startsWith("متاح") ? GREEN : (c.status.startsWith("غير متاح") ? RED : MUTED);
            TextView status = text(c.status, 12, statusColor, false);
            status.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
            row.addView(status, new LinearLayout.LayoutParams(-2, -2));
            row.setOnClickListener(v -> {
                selectedIndex = index;
                candidateInput.setText(candidates.get(index).name);
                selectedView.setText("المحدد: @" + candidates.get(index).name);
            });
            resultList.addView(row, rowLp);
        }
        if (candidates.size() > displayCount) {
            resultList.addView(text("يتم عرض أول 80 اسمًا. القائمة الكاملة محفوظة ويمكن تصديرها.", 12, MUTED, false));
        }
        if (candidates.isEmpty()) resultList.addView(text("لا توجد أسماء بعد. أنشئ قائمة للمراجعة.", 13, MUTED, false));
    }

    private void showSettingsDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), dp(4));
        EditText delay = edit(delayInput == null ? "5" : delayInput.getText().toString(), "5");
        delay.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText duration = edit(durationInput == null ? "30" : durationInput.getText().toString(), "30");
        duration.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText apiKey = edit(prefs.getString("apiKey", ""), "مفتاح USER_API_KEY");
        apiKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(label("مفتاح API الخاص بالسيرفر (لا تشاركه)"));
        box.addView(apiKey, matchWrap());
        box.addView(label("الفاصل الأدنى بين الطلبات بالثواني"));
        box.addView(delay, matchWrap());
        box.addView(label("مدة جلسة المراجعة بالدقائق"));
        box.addView(duration, matchWrap());
        new AlertDialog.Builder(this)
                .setTitle("إعدادات USER")
                .setView(box)
                .setPositiveButton("حفظ", (dialog, which) -> {
                    if (delayInput != null) delayInput.setText(String.valueOf(parseInt(delay.getText().toString(), 5, 1, 3600)));
                    if (durationInput != null) durationInput.setText(String.valueOf(parseInt(duration.getText().toString(), 30, 1, 1440)));
                    String enteredKey = apiKey.getText().toString().trim();
                    if (!enteredKey.isEmpty() && enteredKey.length() < 32) {
                        toast("مفتاح API يجب أن يكون 32 حرفًا على الأقل.");
                        return;
                    }
                    prefs.edit().putString("apiKey", enteredKey).apply();
                    saveState();
                    toast("تم حفظ الإعدادات.");
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void exportResults() {
        if (candidates.isEmpty()) {
            toast("القائمة فارغة.");
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "USER-results.txt");
        startActivityForResult(intent, 41);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 41 && resultCode == RESULT_OK && data != null && data.getData() != null) {
            try {
                StringBuilder out = new StringBuilder();
                for (Candidate c : candidates) out.append("@").append(c.name).append(" - ").append(c.status).append("\n");
                try (java.io.OutputStream stream = getContentResolver().openOutputStream(data.getData())) {
                    stream.write(out.toString().getBytes(StandardCharsets.UTF_8));
                }
                toast("تم تصدير النتائج.");
            } catch (Exception e) {
                toast("تعذر حفظ الملف.");
            }
        }
    }

    private void copyText(String value, String label) {
        if (value == null || value.trim().isEmpty()) {
            toast("لا يوجد نص لنسخه.");
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText(label, value));
        toast("تم النسخ.");
    }

    private String httpGet(String address, String apiKey) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(9000);
            connection.setReadTimeout(14000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "USER-Android/2.0");
            connection.setRequestProperty("X-USER-API-KEY", apiKey);
            int code = connection.getResponseCode();
            InputStream input = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
            if (input == null) return null;
            BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) builder.append(line);
            reader.close();
            return code >= 200 && code < 300 ? builder.toString() : null;
        } catch (Exception e) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private boolean isValidServer(String base) {
        try {
            URL url = new URL(base);
            return "https".equalsIgnoreCase(url.getProtocol()) && url.getHost() != null && !url.getHost().isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isValidUsername(String name) {
        if (name == null || name.length() < 3 || name.length() > 35) return false;
        if (!name.matches("[a-z0-9._]+")) return false;
        if (!name.matches(".*[a-z].*")) return false;
        return true;
    }

    private String encode(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (Exception e) { return value; }
    }

    private void saveState() {
        if (prefs == null) return;
        prefs.edit()
                .putString("server", serverInput == null ? prefs.getString("server", "") : serverInput.getText().toString().trim())
                .putString("phone", phoneInput == null ? prefs.getString("phone", "") : phoneInput.getText().toString().trim())
                .putInt("selectedType", selectedType)
                .putInt("selectedIndex", selectedIndex)
                .putLong("remainingMs", remainingMs)
                .putInt("duration", durationInput == null ? 30 : parseInt(durationInput.getText().toString(), 30, 1, 1440))
                .putInt("delay", delayInput == null ? 5 : parseInt(delayInput.getText().toString(), 5, 1, 3600))
                .putString("candidateInput", candidateInput == null ? "" : candidateInput.getText().toString())
                .putString("candidates", candidatesToJson())
                .apply();
    }

    private String candidatesToJson() {
        JSONArray array = new JSONArray();
        for (Candidate c : candidates) {
            JSONObject item = new JSONObject();
            try {
                item.put("name", c.name);
                item.put("status", c.status);
                array.put(item);
            } catch (Exception ignored) { }
        }
        return array.toString();
    }

    private void loadState() {
        selectedType = prefs.getInt("selectedType", 0);
        selectedIndex = prefs.getInt("selectedIndex", -1);
        remainingMs = prefs.getLong("remainingMs", 0L);
        try {
            JSONArray array = new JSONArray(prefs.getString("candidates", "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                candidates.add(new Candidate(item.optString("name"), item.optString("status", "بانتظار التحقق")));
            }
        } catch (Exception ignored) { }
    }

    private int parseInt(String value, int fallback, int min, int max) {
        try { return Math.max(min, Math.min(max, Integer.parseInt(value.trim()))); }
        catch (Exception e) { return fallback; }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setPadding(0, dp(3), 0, dp(3));
        view.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return view;
    }

    private TextView label(String value) {
        TextView view = text(value, 13, MUTED, false);
        view.setPadding(0, dp(8), 0, dp(4));
        return view;
    }

    private TextView sectionTitle(String value) {
        TextView view = text(value, 18, TEXT, true);
        view.setPadding(0, 0, 0, dp(8));
        return view;
    }

    private EditText edit(String value, String hint) {
        EditText view = new EditText(this);
        view.setText(value);
        view.setHint(hint);
        view.setSingleLine(true);
        view.setTextSize(15);
        view.setTextColor(TEXT);
        view.setHintTextColor(MUTED);
        view.setPadding(dp(12), dp(9), dp(12), dp(9));
        view.setBackground(makeBackground(0xE81A2631, 0x663E5A70, 7));
        view.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return view;
    }

    private Button button(String value, int color) {
        Button b = new Button(this);
        b.setText(value);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(14);
        b.setMinHeight(dp(48));
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));
        return b;
    }

    private Button smallButton(String value, int color) {
        Button b = button(value, color);
        b.setTextSize(18);
        b.setMinHeight(dp(40));
        return b;
    }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));
        box.setBackground(makeBackground(PANEL, 0x555F8094, 10));
        return box;
    }

    private LinearLayout horizontalRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return row;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void addSpace(LinearLayout parent, int height) {
        View space = new View(this);
        parent.addView(space, new LinearLayout.LayoutParams(1, dp(height)));
    }

    private GradientDrawable makeBackground(int color, int stroke, int radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radiusDp));
        bg.setStroke(dp(1), stroke);
        return bg;
    }
}
