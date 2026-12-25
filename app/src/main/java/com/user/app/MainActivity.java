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
    private static final int DARK = Color.rgb(8, 12, 28);
    private static final int PANEL = 0xF0182038;
    private static final int BLUE = Color.rgb(124, 108, 255);
    private static final int BAR_BLUE = Color.rgb(13, 19, 43);
    private static final int GREEN = Color.rgb(66, 211, 238);
    private static final int RED = Color.rgb(255, 94, 120);
    private static final int PURPLE = Color.rgb(157, 112, 255);
    private static final int TEXT = Color.rgb(245, 247, 255);
    private static final int MUTED = Color.rgb(165, 177, 205);
    private static final String PREFS = "user_app_state";
    private static final String PAIR_PATH = "/pair";
    private static final String CHECK_PATH = "/check";
    private static final String STATUS_PATH = "/status";
    private boolean whatsappConnected = false;
    private boolean pairingPending = false;
    private boolean showAvailableOnly = false;
    private boolean queueReviewMode = false;
    private int pairPollCount = 0;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final ArrayList<Candidate> candidates = new ArrayList<>();
    private final Random random = new Random();

    private SharedPreferences prefs;
    private String deviceToken;
    private EditText serverInput, phoneInput, candidateInput, amountInput, durationInput, delayInput, autoCountInput, baseNameInput, relatedCountInput;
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
    private boolean batchRunning = false;
    private int batchCursor = 0;
    private int batchLimit = 0;
    private int batchStartIndex = 0;
    private Runnable batchRunnable;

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
        deviceToken = prefs.getString("deviceToken", "");
        if (deviceToken.isEmpty()) { deviceToken = java.util.UUID.randomUUID().toString(); prefs.edit().putString("deviceToken", deviceToken).apply(); }
        loadState();
        getWindow().setStatusBarColor(BAR_BLUE);
        getWindow().setNavigationBarColor(DARK);
        buildScreen();
        refreshResults();
        updateTimerText();
        restoreConnectionState();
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
        frame.setBackgroundColor(DARK);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        page.setPadding(dp(18), dp(16), dp(18), dp(24));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);
        frame.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = text("USER", 28, GREEN, true);
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1f));
        ImageView avatar = new ImageView(this);
        avatar.setImageResource(com.user.app.R.drawable.user_icon);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setBackground(makeBackground(0xFF182344, 0xAA42D3EE, 50));
        avatar.setClipToOutline(true);
        avatar.setElevation(dp(5));
        LinearLayout.LayoutParams avatarLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        avatarLp.setMargins(dp(8), 0, dp(8), 0);
        header.addView(avatar, avatarLp);
        TextView brandSub = text(whatsappConnected ? "متصل بواتساب ●" : "فاحص أسماء واتساب", 13, whatsappConnected ? GREEN : MUTED, true);
        header.addView(brandSub);
        page.addView(header, matchWrap());
        addSpace(page, 18);

        serverInput = edit("https://user-backend-tzt0.onrender.com", "");
        serverInput.setVisibility(View.GONE);

        if (!whatsappConnected) {
            LinearLayout hero = card();
            hero.setPadding(dp(20), dp(22), dp(20), dp(22));
            TextView symbol = text("◉", 54, GREEN, true);
            symbol.setGravity(Gravity.CENTER);
            hero.addView(symbol, matchWrap());
            TextView title = text("ربط حساب واتساب", 25, TEXT, true);
            title.setGravity(Gravity.CENTER);
            hero.addView(title, matchWrap());
            TextView desc = text("أدخل رقمك الدولي لطلب كود الربط. بعد إدخال الكود في واتساب سنتحقق من نجاح الاتصال تلقائيًا.", 14, MUTED, false);
            desc.setGravity(Gravity.CENTER);
            desc.setPadding(dp(4), dp(10), dp(4), dp(18));
            hero.addView(desc, matchWrap());
            hero.addView(label("رقم واتساب مع مفتاح الدولة"));
            phoneInput = edit(prefs.getString("phone", ""), "مثال: 972598xxxxxx");
            phoneInput.setInputType(InputType.TYPE_CLASS_PHONE);
            hero.addView(phoneInput, matchWrap());
            addSpace(hero, 12);
            pairButton = button("طلب كود الربط", GREEN);
            hero.addView(pairButton, matchWrap());
            pairButton.setOnClickListener(v -> requestPairingCode());
            codeView = text("سيظهر كود الربط هنا", 19, GREEN, true);
            codeView.setGravity(Gravity.CENTER);
            codeView.setPadding(0, dp(18), 0, dp(8));
            hero.addView(codeView, matchWrap());
            Button copyCode = button("نسخ الكود وفتح واتساب", BLUE);
            hero.addView(copyCode, matchWrap());
            copyCode.setOnClickListener(v -> copyPairingCode());
            statusView = text("بانتظار طلب الربط", 14, MUTED, false);
            statusView.setGravity(Gravity.CENTER);
            statusView.setPadding(0, dp(12), 0, 0);
            hero.addView(statusView, matchWrap());
            page.addView(hero, matchWrap());
            addSpace(page, 12);
            LinearLayout steps = card();
            steps.addView(sectionTitle("طريقة الربط"));
            steps.addView(text("١. اطلب كود الربط من هنا.\n٢. افتح واتساب ← الأجهزة المرتبطة ← ربط جهاز.\n٣. اختر الربط برقم الهاتف وأدخل الكود.\n٤. اترك التطبيق مفتوحًا حتى يتأكد الاتصال وينقلك للرئيسية.", 14, MUTED, false), matchWrap());
            page.addView(steps, matchWrap());
        } else {
            LinearLayout connected = card();
            connected.setBackground(makeBackground(0xFF111E3D, 0xFF315B91, 16));
            connected.addView(text("✓  تم الاتصال بنجاح", 21, GREEN, true), matchWrap());
            connected.addView(text("حساب واتساب متصل وجاهز للفحص", 14, MUTED, false), matchWrap());
            page.addView(connected, matchWrap());
            addSpace(page, 12);

            LinearLayout nav = horizontalRow();
            Button all = button("الرئيسية والفحص", GREEN);
            Button available = button("الأسماء المتاحة", BLUE);
            LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(0, dp(50), 1f);
            navLp.setMargins(dp(3), 0, dp(3), 0);
            nav.addView(all, navLp); nav.addView(available, navLp);
            all.setOnClickListener(v -> { showAvailableOnly=false; refreshResults(); statusView.setText("عرض كل الأسماء."); });
            available.setOnClickListener(v -> { showAvailableOnly=true; refreshResults(); statusView.setText("يعرض الآن الأسماء المؤكدة المتاحة فقط."); });
            page.addView(nav, matchWrap());
            addSpace(page, 12);

            LinearLayout stats = card();
            stats.addView(sectionTitle("ملخص الفحص"));
            countsView = text("المتاح: 0  |  غير المتاح: 0  |  بانتظار المراجعة: 0", 14, GREEN, true);
            stats.addView(countsView, matchWrap());
            progressView = text("التقدم: 0 / 0", 13, MUTED, false);
            stats.addView(progressView, matchWrap());
            page.addView(stats, matchWrap());
            addSpace(page, 12);

            LinearLayout typesCard = card();
            typesCard.addView(sectionTitle("توليد قائمة المرشّحات"));
            String[] typeLabels = {"ثلاثي", "شبه ثلاثي", "رباعي", "شبه رباعي", "خماسي"};
            LinearLayout typeRow = horizontalRow();
            for (int i=0;i<typeLabels.length;i++) {
                final int ix=i;
                Button b=smallButton(typeLabels[i], i==selectedType?GREEN:BLUE);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(44),1f);
                lp.setMargins(dp(2),0,dp(2),0); typeRow.addView(b,lp);
                b.setOnClickListener(v->{
                    selectedType=ix;
                    for(int j=0;j<typeRow.getChildCount();j++) ((Button)typeRow.getChildAt(j)).setBackgroundTintList(android.content.res.ColorStateList.valueOf(j==selectedType?GREEN:BLUE));
                    saveState();
                });
            }
            typesCard.addView(typeRow,matchWrap());
            page.addView(typesCard,matchWrap()); addSpace(page,12);

            LinearLayout relatedCard = card();
            relatedCard.addView(sectionTitle("توليد أسماء قريبة من اسم معين"));
            relatedCard.addView(label("اكتب الاسم الأساسي مثل razan"));
            baseNameInput=edit("","razan"); baseNameInput.setSingleLine(true);
            relatedCard.addView(baseNameInput,matchWrap());
            relatedCard.addView(label("عدد الاقتراحات (1–3000)"));
            relatedCountInput=edit(String.valueOf(prefs.getInt("relatedCount",100)),"100");
            relatedCountInput.setInputType(InputType.TYPE_CLASS_NUMBER);
            relatedCard.addView(relatedCountInput,matchWrap());
            Button relatedGenerate=button("توليد الأسماء القريبة",GREEN);
            relatedCard.addView(relatedGenerate,matchWrap());
            relatedGenerate.setOnClickListener(v->generateCandidates(relatedCountInput, true));
            page.addView(relatedCard,matchWrap()); addSpace(page,12);

            LinearLayout randomCard = card();
            randomCard.addView(sectionTitle("توليد أسماء حسب النوع"));
            randomCard.addView(label("عدد الأسماء (1–3000)"));
            amountInput=edit(String.valueOf(prefs.getInt("generateCount",100)),"100");
            amountInput.setInputType(InputType.TYPE_CLASS_NUMBER);
            randomCard.addView(amountInput,matchWrap());
            Button generate=button("توليد قائمة الأسماء",GREEN);
            randomCard.addView(generate,matchWrap());
            generate.setOnClickListener(v->generateCandidates(amountInput, false));
            page.addView(randomCard,matchWrap()); addSpace(page,12);

            LinearLayout session=card();
            session.addView(sectionTitle("جلسة المراجعة"));
            session.addView(label("مدة الجلسة بالدقائق"));
            durationInput=edit(String.valueOf(prefs.getInt("duration",30)),"30"); durationInput.setInputType(InputType.TYPE_CLASS_NUMBER); session.addView(durationInput,matchWrap());
            session.addView(label("عدد الأسماء في الجلسة (1–3000)"));
            autoCountInput=edit(String.valueOf(prefs.getInt("autoCount",3)),"3"); autoCountInput.setInputType(InputType.TYPE_CLASS_NUMBER); session.addView(autoCountInput,matchWrap());
            session.addView(label("الفاصل بين الفحوصات بالثواني (5–3600)"));
            delayInput=edit(String.valueOf(parseInt(String.valueOf(prefs.getInt("delay",5)),5,5,3600)),"5"); delayInput.setInputType(InputType.TYPE_CLASS_NUMBER); session.addView(delayInput,matchWrap());
            timerView=text("الوقت المتبقي: --:--",22,TEXT,true); session.addView(timerView,matchWrap());
            sessionButton=button("بدء جلسة المراجعة",GREEN); session.addView(sessionButton,matchWrap());
            sessionButton.setOnClickListener(v->{if(sessionRunning || batchRunning)pauseSession(true);else resumeSession();});
            page.addView(session,matchWrap()); addSpace(page,12);

            LinearLayout selected=card();
            selected.addView(sectionTitle("فحص اسم محدد"));
            candidateInput=edit("","اكتب الاسم أو اختره من القائمة"); candidateInput.setSingleLine(true);
            selected.addView(candidateInput,matchWrap());
            LinearLayout actions=horizontalRow();
            checkButton=button("فحص الاسم",GREEN); Button copy=button("نسخ الاسم",BLUE);
            LinearLayout.LayoutParams actLp=new LinearLayout.LayoutParams(0,dp(50),1f); actLp.setMargins(dp(3),0,dp(3),0);
            actions.addView(checkButton,actLp); actions.addView(copy,actLp); selected.addView(actions,matchWrap());
            copy.setOnClickListener(v->copyText(candidateInput.getText().toString().trim(),"username"));
            checkButton.setOnClickListener(v->checkOneCandidate());
            Button queueModeButton = button("تشغيل وضع القائمة: التالي تلقائيًا", BLUE);
            selected.addView(queueModeButton, matchWrap());
            queueModeButton.setOnClickListener(v -> {
                queueReviewMode = !queueReviewMode;
                queueModeButton.setText(queueReviewMode ? "إيقاف وضع القائمة" : "تشغيل وضع القائمة: التالي تلقائيًا");
                if (queueReviewMode) {
                    selectNextPendingCandidate();
                    statusView.setText("وضع القائمة يعمل: بعد كل فحص يدوي سنجهّز الاسم التالي تلقائيًا. لن يُرسل فحص دون ضغطك.");
                } else {
                    statusView.setText("تم إيقاف وضع القائمة.");
                }
            });
            statusView=text("اختر اسمًا ثم ابدأ جلسة المراجعة.",14,MUTED,false); selected.addView(statusView,matchWrap());
            page.addView(selected,matchWrap()); addSpace(page,12);

            LinearLayout results=card();
            results.addView(sectionTitle(showAvailableOnly?"الأسماء المتاحة":"قائمة الأسماء والنتائج"));
            Button export=button("تصدير القائمة TXT",BLUE); results.addView(export,matchWrap()); export.setOnClickListener(v->exportResults());
            resultList=new LinearLayout(this); resultList.setOrientation(LinearLayout.VERTICAL); results.addView(resultList,matchWrap());
            page.addView(results,matchWrap()); addSpace(page,12);
            Button disconnect=button("فصل الحساب وإعادة الربط",RED);
            page.addView(disconnect,matchWrap());
            disconnect.setOnClickListener(v->{whatsappConnected=false; pairingPending=false; buildScreen();});
        }
        setContentView(frame);
        refreshResults();
        updateTimerText();
    }

    private void generateCandidates(EditText countField, boolean related) {
        int count = parseInt(countField.getText().toString(), 100, 1, 3000);
        String baseName = related && baseNameInput != null ? baseNameInput.getText().toString().trim().toLowerCase(Locale.ROOT).replaceFirst("^@", "") : "";
        if (related && baseName.isEmpty()) { toast("اكتب الاسم الأساسي أولًا."); return; }
        if (related) prefs.edit().putInt("relatedCount", count).apply();
        else prefs.edit().putInt("generateCount", count).apply();
        int lettersCount;
        boolean withSeparator;
        switch (selectedType) {
            case 0: lettersCount = 3; withSeparator = false; break; // ثلاثي
            case 1: lettersCount = 3; withSeparator = true; break;  // شبه ثلاثي
            case 2: lettersCount = 4; withSeparator = false; break; // رباعي
            case 3: lettersCount = 4; withSeparator = true; break;  // شبه رباعي
            default: lettersCount = 5; withSeparator = false; break; // خماسي
        }

        LinkedHashSet<String> usedNames = new LinkedHashSet<>();
        for (Candidate oldCandidate : candidates) usedNames.add(oldCandidate.name.toLowerCase(Locale.ROOT));
        LinkedHashSet<String> names = new LinkedHashSet<>();
        int attempts = 0;
        int maxAttempts = Math.max(1000, count * 500);
        while (names.size() < count && attempts < maxAttempts) {
            attempts++;
            String freshName = related ? makeRelatedCandidate(baseName, attempts, selectedType) : makeCandidate(lettersCount, withSeparator);
            if (isValidUsername(freshName) && !usedNames.contains(freshName.toLowerCase(Locale.ROOT))) names.add(freshName);
        }

        batchStartIndex = candidates.size();
        for (String name : names) candidates.add(new Candidate(name, "بانتظار التحقق"));
        selectedIndex = candidates.isEmpty() ? -1 : batchStartIndex;
        remainingMs = 0L;
        pauseSession(false);
        if (selectedIndex >= 0) candidateInput.setText(candidates.get(selectedIndex).name);
        statusView.setText("تمت إضافة " + names.size() + " أسماء جديدة دون تكرار. إجمالي القائمة: " + candidates.size() + ".");
        saveState();
        refreshResults();
        updateTimerText();
    }

    private String makeRelatedCandidate(String base, int attempt, int type) {
        String clean = base.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        int letters = type == 0 || type == 1 ? 3 : (type == 2 || type == 3 ? 4 : 5);
        boolean separator = type == 1 || type == 3;
        if (clean.isEmpty()) return makeCandidate(letters, separator);
        int coreLength = letters - 1;
        String fragment;
        if (clean.length() >= coreLength) {
            int start = (attempt / 26) % (clean.length() - coreLength + 1);
            fragment = clean.substring(start, start + coreLength);
        } else {
            StringBuilder seed = new StringBuilder(clean);
            while (seed.length() < coreLength) seed.append(clean.charAt(seed.length() % clean.length()));
            fragment = seed.substring(0, coreLength);
        }
        String alphabet = "abcdefghijklmnopqrstuvwxyz0123456789";
        char extra = alphabet.charAt(attempt % alphabet.length());
        int insertAt = (attempt / alphabet.length()) % (coreLength + 1);
        StringBuilder candidate = new StringBuilder(fragment);
        candidate.insert(insertAt, extra);
        if (separator) {
            int split = 1 + ((attempt / 7) % (candidate.length() - 1));
            candidate.insert(split, attempt % 2 == 0 ? '_' : '.');
        }
        return candidate.toString();
    }

    private String makeCandidate(int lettersCount, boolean withSeparator) {
        String chars = "abcdefghijklmnopqrstuvwxyz";
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < lettersCount; i++) {
            name.append(chars.charAt(random.nextInt(chars.length())));
        }
        if (withSeparator) {
            int position = 1 + random.nextInt(name.length() - 1);
            name.insert(position, random.nextBoolean() ? '_' : '.');
        }
        return name.toString();
    }

    private void startBatchCheck() {
        if (batchRunning) return;
        if (candidates.isEmpty()) { toast("ولّد قائمة الأسماء أولًا."); return; }
        String phone = prefs.getString("phone", "").replaceAll("[^0-9]", "");
        if (phone.length() < 6) { toast("اربط حساب واتساب أولًا."); return; }
        batchCursor = Math.min(batchStartIndex, candidates.size());
        int selectedBatchSize = parseInt(autoCountInput == null ? String.valueOf(prefs.getInt("autoCount",3)) : autoCountInput.getText().toString(), 3, 1, 3000);
        batchLimit = Math.min(candidates.size(), batchCursor + selectedBatchSize);
        batchRunning = true;
        if (sessionButton != null) sessionButton.setText("إيقاف الفحص مؤقتًا");
        statusView.setText("بدء فحص " + (batchLimit - batchCursor) + " أسماء جديدة بالتتابع.");
        checkNextCandidate();
    }

    private void checkNextCandidate() {
        if (!batchRunning) return;
        while (batchCursor < batchLimit && !candidates.get(batchCursor).status.equals("بانتظار التحقق")) batchCursor++;
        if (batchCursor >= batchLimit) {
            batchRunning = false;
            if (sessionButton != null) sessionButton.setText("إعادة فحص القائمة");
            statusView.setText("اكتمل فحص الدفعة الجديدة. راجع النتائج في القائمة.");
            saveState(); refreshResults();
            return;
        }
        final Candidate candidate = candidates.get(batchCursor++);
        final String phone = prefs.getString("phone", "").replaceAll("[^0-9]", "");
        final String base = serverInput.getText().toString().trim().replaceAll("/+$", "");
        if (!isValidServer(base)) {
            batchRunning = false;
            statusView.setText("عنوان السيرفر غير صالح. لم أغيّر إعداد الاتصال.");
            return;
        }
        statusView.setText("يفحص الآن @" + candidate.name + " (" + (batchCursor - batchStartIndex) + " / " + (batchLimit - batchStartIndex) + ")");
        final String requestUrl = base + CHECK_PATH + "?phone=" + encode(phone) + "&username=" + encode(candidate.name);
        network.execute(() -> {
            String body = httpGet(requestUrl, deviceToken);
            runOnUiThread(() -> {
                if (!batchRunning) return;
                if (body == null) {
                    candidate.status = "تعذر الفحص — تحقق من الاتصال";
                    saveState(); refreshResults();
                    batchRunning = false;
                    if (sessionButton != null) sessionButton.setText("إعادة المحاولة");
                    statusView.setText("انقطع الاتصال عند @" + candidate.name + ". أوقفت الطابور.");
                    return;
                }
                try {
                    JSONObject json = new JSONObject(body);
                    String apiStatus = json.optString("status", "");
                    String error = json.optString("error", "");
                    if (!error.isEmpty() || "error".equalsIgnoreCase(apiStatus) || "invalid".equalsIgnoreCase(apiStatus)) {
                        candidate.status = "تعذر الفحص — " + (error.isEmpty() ? json.optString("note", "رد غير مؤكد") : error);
                        saveState(); refreshResults();
                        batchRunning = false;
                        if (sessionButton != null) sessionButton.setText("إعادة المحاولة");
                        statusView.setText("لم تصل نتيجة مؤكدة للاسم @" + candidate.name + ". أوقفت الفحص.");
                        return;
                    }
                    boolean available = json.optBoolean("available", "available".equalsIgnoreCase(apiStatus));
                    candidate.status = available ? "متاح حسب رد واتساب" : "غير متاح حسب رد واتساب";
                    saveState(); refreshResults();
                    statusView.setText("نتيجة @" + candidate.name + ": " + candidate.status);
                } catch (Exception e) {
                    candidate.status = "تعذر الفحص — رد غير مفهوم";
                    saveState(); refreshResults();
                    batchRunning = false;
                    if (sessionButton != null) sessionButton.setText("إعادة المحاولة");
                    statusView.setText("رد غير مفهوم من السيرفر؛ أوقفت الفحص.");
                    return;
                }
                if (batchRunning) {
                    long delay = parseInt(delayInput.getText().toString(), 5, 5, 3600) * 1000L;
                    batchRunnable = () -> checkNextCandidate();
                    handler.postDelayed(batchRunnable, delay);
                }
            });
        });
    }

    private void selectNextPendingCandidate() {
        if (candidates.isEmpty() || candidateInput == null) return;
        int start = selectedIndex < 0 ? 0 : selectedIndex + 1;
        for (int offset = 0; offset < candidates.size(); offset++) {
            int index = (start + offset) % candidates.size();
            Candidate candidate = candidates.get(index);
            if (candidate.status.equals("بانتظار التحقق")) {
                selectedIndex = index;
                candidateInput.setText(candidate.name);
                saveState();
                return;
            }
        }
        queueReviewMode = false;
        statusView.setText("انتهت الأسماء التي تنتظر المراجعة.");
    }

    private void checkOneCandidate() {
        String name = candidateInput.getText().toString().trim().toLowerCase(Locale.ROOT).replaceFirst("^@", "");
        String phone = prefs.getString("phone", "").replaceAll("[^0-9]", "");
        String base = serverInput.getText().toString().trim().replaceAll("/+$", "");

        if (phone.length() < 6) {
            toast("أدخل رقمك الدولي أولًا.");
            return;
        }
        if (!isValidUsername(name)) {
            toast("صيغة الاسم غير صحيحة. استخدم الحروف الإنجليزية مع النقطة أو الشرطة السفلية عند الحاجة.");
            return;
        }
        if (!matchesSelectedType(name)) {
            toast("الاسم لا يطابق النوع المحدد: " + new String[]{"ثلاثي","شبه ثلاثي","رباعي","شبه رباعي","خماسي"}[selectedType] + ". اختر اسمًا من نفس الفئة.");
            return;
        }
        if (!isValidServer(base)) {
            toast("أدخل عنوان سيرفر HTTPS صالحًا أولًا.");
            return;
        }
        long delay = parseInt(delayInput.getText().toString(), 5, 1, 3600) * 1000L;
        long elapsed = System.currentTimeMillis() - lastCheckAt;
        if (lastCheckAt > 0 && elapsed < delay) {
            toast("انتظر " + Math.max(1, (delay - elapsed + 999) / 1000) + " ثانية قبل الطلب التالي.");
            return;
        }
        lastCheckAt = System.currentTimeMillis();
        checkButton.setEnabled(false);
        statusView.setText("جارٍ طلب نتيجة الاسم المحدد: @" + name);
        final String requestUrl = base + CHECK_PATH + "?phone=" + encode(phone) + "&username=" + encode(name);
        network.execute(() -> {
            String body = httpGet(requestUrl, deviceToken);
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
                    if ("invalid".equalsIgnoreCase(status) || "error".equalsIgnoreCase(status)) {
                        statusView.setText("لم نحصل على نتيجة مؤكدة: " + json.optString("note", "الاسم غير صالح أو تعذر فحصه."));
                        return;
                    }
                    boolean available = json.optBoolean("available", "available".equalsIgnoreCase(status));
                    String result = available ? "متاح حسب رد السيرفر" : "غير متاح حسب رد السيرفر";
                    upsertCandidate(name, result);
                    statusView.setText("نتيجة @" + name + ": " + result);
                    saveState();
                    refreshResults();
                    if (queueReviewMode) {
                        selectNextPendingCandidate();
                        statusView.setText("نتيجة @" + name + ": " + result + ". تم تجهيز الاسم التالي؛ اضغط فحص الاسم للمتابعة.");
                    }
                } catch (Exception e) {
                    statusView.setText("رد السيرفر غير مفهوم. لم يتم حفظ نتيجة.");
                }
            });
        });
    }

    private void restoreConnectionState() {
        String phone=prefs.getString("phone","");
        if(phone.length()<8)return;
        network.execute(()->{
            String body=httpGet("https://user-backend-tzt0.onrender.com"+STATUS_PATH+"?phone="+encode(phone),deviceToken);
            if(body==null)return;
            try{
                if(new JSONObject(body).optBoolean("connected",false)){
                    runOnUiThread(()->{whatsappConnected=true;pairingPending=false;buildScreen();});
                }
            }catch(Exception ignored){}
        });
    }

    private void requestPairingCode() {
        String phone=phoneInput.getText().toString().replaceAll("[^0-9]","");
        String base="https://user-backend-tzt0.onrender.com";
        if(phone.length()<8||phone.length()>15){toast("أدخل رقمًا دوليًا صحيحًا مع مفتاح الدولة.");return;}
        prefs.edit().putString("phone",phone).putString("server",base).apply();
        pairButton.setEnabled(false); codeView.setText("جارٍ إنشاء كود الربط...");
        statusView.setText("نتصل بواتساب ونجهّز الكود، قد يستغرق ذلك عدة ثوانٍ.");
        network.execute(()->{
            String body=httpGet(base+PAIR_PATH+"?phone="+encode(phone),deviceToken);
            runOnUiThread(()->{
                pairButton.setEnabled(true);
                if(body==null){codeView.setText("تعذر الوصول للسيرفر. اضغط إعادة المحاولة.");statusView.setText("فشل الاتصال بالسيرفر.");return;}
                try{
                    JSONObject json=new JSONObject(body); String code=json.optString("code","").trim();
                    if(code.isEmpty() && !json.optBoolean("connected",false)){codeView.setText(json.optString("error","لم يصل كود الربط."));statusView.setText("لم يتم إنشاء الكود.");return;}
                    if(!code.isEmpty()){ pairingCode=code; codeView.setText("كود الربط: "+pairingCode+"\nانسخه وأدخله في واتساب."); }
                    else { codeView.setText("الجلسة موجودة؛ نتحقق من اتصال واتساب..."); }
                    statusView.setText("بانتظار إدخال الكود في واتساب…"); pairingPending=true; pairPollCount=0;
                    handler.removeCallbacks(pairPollRunnable); handler.postDelayed(pairPollRunnable,2500);
                }catch(Exception e){codeView.setText("رد السيرفر غير مفهوم.");}
            });
        });
    }

    private final Runnable pairPollRunnable = new Runnable() {
        @Override public void run() {
            if(!pairingPending || whatsappConnected) return;
            if(pairPollCount++>=60){
                pairingPending=false;
                if(statusView!=null) statusView.setText("انتهت مهلة الانتظار. إذا أدخلت الكود ولم يتصل، اطلب كودًا جديدًا.");
                if(codeView!=null) codeView.setText("لم نتأكد من الاتصال بعد. يمكنك إعادة المحاولة.");
                return;
            }
            String phone=prefs.getString("phone","");
            String url="https://user-backend-tzt0.onrender.com"+STATUS_PATH+"?phone="+encode(phone);
            network.execute(()->{
                String body=httpGet(url,deviceToken);
                runOnUiThread(()->{
                    if(!pairingPending)return;
                    try{
                        JSONObject statusJson = body == null ? null : new JSONObject(body);
                        if(statusJson != null && statusJson.optBoolean("connected",false) && "connected".equalsIgnoreCase(statusJson.optString("state",""))){
                            pairingPending=false; whatsappConnected=true;
                            prefs.edit().putBoolean("waConnected",true).apply();
                            toast("تم الاتصال بنجاح.");
                            buildScreen();
                            return;
                        }
                        if(statusJson != null && "closed".equalsIgnoreCase(statusJson.optString("state",""))){
                            pairingPending=false;
                            if(statusView!=null) statusView.setText("انقطع اتصال واتساب قبل اكتمال الربط. اطلب كودًا جديدًا وحاول مرة أخرى.");
                            if(codeView!=null) codeView.setText("لم تكتمل الجلسة. لم يتم إدخالك إلى التطبيق.");
                            return;
                        }
                    }catch(Exception ignored){}
                    if(statusView!=null) statusView.setText("حالة الاتصال: "+(body == null ? "السيرفر لا يرد" : safeStatusState(body))+" — بانتظار تأكيد واتساب… ("+(pairPollCount*3)+" ثانية)");
                    handler.postDelayed(pairPollRunnable,3000);
                });
            });
        }
    };

    private String safeStatusState(String body) {
        try { return new JSONObject(body).optString("state", "غير معروفة"); }
        catch (Exception e) { return "رد غير مفهوم"; }
    }

    private void copyPairingCode() {
        if (pairingCode.isEmpty()) {
            toast("اطلب كود الربط أولًا.");
            return;
        }
        copyText(pairingCode.replaceAll("[^A-Za-z0-9]", ""), "pairing-code");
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
        sessionButton.setText("إيقاف الفحص مؤقتًا");
        statusView.setText("بدأت المراجعة التلقائية للأسماء بالتتابع.");
        statusView.setText("بدأ مؤقت الجلسة. اختر اسمًا من القائمة لفحصه يدويًا.");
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
        if (batchRunnable != null) handler.removeCallbacks(batchRunnable);
        batchRunnable = null;
        batchRunning = false;
        boolean wasRunning = sessionRunning;
        sessionRunning = false;
        if (sessionButton != null) sessionButton.setText(remainingMs > 0L ? "استكمال الفحص" : "بدء الفحص التلقائي");
        updateTimerText();
        saveState();
        if (showMessage && wasRunning) statusView.setText("تم إيقاف جلسة المراجعة مؤقتًا. يمكنك الاستكمال لاحقًا.");
    }

    private void updateTimerText() {
        if (timerView == null) return;
        long seconds = Math.max(0L, remainingMs / 1000L);
        timerView.setText(String.format(Locale.US, "الوقت المتبقي: %02d:%02d", seconds / 60L, seconds % 60L));
        if (sessionButton != null && !sessionRunning) {
            sessionButton.setText(remainingMs > 0L ? "استكمال الفحص" : "بدء الفحص التلقائي");
        }
    }

    private void upsertCandidate(String name, String status) {
        for (int i = 0; i < candidates.size(); i++) {
            Candidate c = candidates.get(i);
            if (showAvailableOnly && !c.status.startsWith("متاح")) continue;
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
            if (showAvailableOnly && !c.status.startsWith("متاح")) continue;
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
                if (selectedView != null) selectedView.setText("المحدد: @" + candidates.get(index).name);
                statusView.setText("تم اختيار @" + candidates.get(index).name + " من القائمة. اضغط «فحص الاسم» للتحقق منه.");
                saveState();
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
        EditText autoCount = edit(autoCountInput == null ? String.valueOf(prefs.getInt("autoCount",3)) : autoCountInput.getText().toString(), "3");
        autoCount.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.addView(label("عدد الأسماء للفحص التلقائي (1–500)"));
        box.addView(autoCount, matchWrap());
        box.addView(label("الفاصل بين الفحوصات بالثواني (5–3600)"));
        box.addView(delay, matchWrap());
        box.addView(label("مدة جلسة المراجعة بالدقائق"));
        box.addView(duration, matchWrap());
        new AlertDialog.Builder(this)
                .setTitle("إعدادات USER")
                .setView(box)
                .setPositiveButton("حفظ", (dialog, which) -> {
                    if (delayInput != null) delayInput.setText(String.valueOf(parseInt(delay.getText().toString(), 5, 1, 3600)));
                    if (durationInput != null) durationInput.setText(String.valueOf(parseInt(duration.getText().toString(), 30, 1, 1440)));
                    if (autoCountInput != null) autoCountInput.setText(String.valueOf(parseInt(autoCount.getText().toString(), 3, 1, 3000)));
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

    private String httpGet(String address, String deviceToken) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(90000);
            connection.setReadTimeout(90000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "USER-Android/2.0");
            connection.setRequestProperty("X-USER-DEVICE-TOKEN", deviceToken);
            int code = connection.getResponseCode();
            InputStream input = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
            if (input == null) return null;
            BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) builder.append(line);
            reader.close();
            return builder.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private boolean isValidServer(String base) {
        try {
            URL url = new URL(base);
            return "https".equalsIgnoreCase(url.getProtocol()) && url.getHost() != null && url.getHost().equalsIgnoreCase("user-backend-tzt0.onrender.com");
        } catch (Exception e) {
            return false;
        }
    }

    private boolean matchesSelectedType(String name) {
        if (name == null) return false;
        String value = name.toLowerCase(Locale.ROOT);
        int separators = 0;
        int letters = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '.' || c == '_') separators++;
            else if (c >= 'a' && c <= 'z') letters++;
            else return false;
        }
        switch (selectedType) {
            case 0: return letters == 3 && separators == 0;
            case 1: return letters == 3 && separators == 1 && value.length() == 4;
            case 2: return letters == 4 && separators == 0;
            case 3: return letters == 4 && separators == 1 && value.length() == 5;
            case 4: return letters == 5 && separators == 0;
            default: return false;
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
                .putInt("generateCount", amountInput == null ? prefs.getInt("generateCount", 100) : parseInt(amountInput.getText().toString(), 100, 1, 3000))
                .putInt("relatedCount", relatedCountInput == null ? prefs.getInt("relatedCount", 100) : parseInt(relatedCountInput.getText().toString(), 100, 1, 3000))
                .putInt("duration", durationInput == null ? 30 : parseInt(durationInput.getText().toString(), 30, 1, 1440))
                .putInt("delay", delayInput == null ? 5 : parseInt(delayInput.getText().toString(), 5, 5, 3600))
                .putInt("autoCount", autoCountInput == null ? prefs.getInt("autoCount", 3) : parseInt(autoCountInput.getText().toString(), 3, 1, 3000))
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
        view.setBackground(makeBackground(0xF01B2745, 0x665E6FAD, 13));
        view.setElevation(dp(1));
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
        int top = color == GREEN ? 0xFF42D3EE : (color == RED ? 0xFFFF5E78 : 0xFF8C79FF);
        int bottom = color == GREEN ? 0xFF248BAF : (color == RED ? 0xFFC6385A : 0xFF5C4BC8);
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
        shape.setCornerRadius(dp(13));
        shape.setStroke(dp(1), 0x335FFFFF);
        b.setBackground(shape);
        b.setElevation(dp(3));
        b.setPadding(dp(10), dp(5), dp(10), dp(5));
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
        box.setPadding(dp(16), dp(15), dp(16), dp(15));
        GradientDrawable panel = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xF01A2542, 0xF010172D});
        panel.setCornerRadius(dp(18));
        panel.setStroke(dp(1), 0x554F65A8);
        box.setBackground(panel);
        box.setElevation(dp(4));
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