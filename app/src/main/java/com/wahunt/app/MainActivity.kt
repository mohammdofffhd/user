package com.wahunt.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.CountDownTimer
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.random.Random

private data class Candidate(val name: String, var status: String = "بانتظار التحقق")

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("wahunt_data", MODE_PRIVATE) }
    private val candidates = mutableListOf<Candidate>()
    private var currentIndex = 0
    private var timer: CountDownTimer? = null
    private var remainingMs = 0L
    private var running = false

    private lateinit var lengthSpinner: Spinner
    private lateinit var patternSpinner: Spinner
    private lateinit var customLength: EditText
    private lateinit var amountInput: EditText
    private lateinit var durationInput: EditText
    private lateinit var statusView: TextView
    private lateinit var timerView: TextView
    private lateinit var currentNameView: TextView
    private lateinit var progressView: TextView
    private lateinit var resultsBox: LinearLayout
    private lateinit var startButton: Button

    private val dark = Color.rgb(16, 24, 32)
    private val panel = Color.rgb(27, 39, 50)
    private val accent = Color.rgb(14, 159, 110)
    private val light = Color.rgb(238, 244, 248)
    private val muted = Color.rgb(165, 180, 195)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadState()
        buildUi()
        refreshUi()
    }

    override fun onDestroy() {
        timer?.cancel()
        saveState()
        super.onDestroy()
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(dark)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(28))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(text("WAHUNT", 30f, light, true))
        root.addView(text("منظّم أسماء المستخدمين", 15f, muted))
        root.addView(space(16))
        root.addView(panelTitle("إعداد قائمة المرشّحات"))

        lengthSpinner = spinner(listOf("ثلاثي — 3", "رباعي — 4", "خماسي — 5", "مخصص"))
        root.addView(label("طول الاسم"))
        root.addView(lengthSpinner)

        customLength = input("الطول المخصص من 3 إلى 35", InputType.TYPE_CLASS_NUMBER)
        root.addView(customLength)

        patternSpinner = spinner(
            listOf(
                "مزيج (حروف وأرقام ورموز)",
                "حروف صغيرة فقط",
                "شرطة في البداية مثل _rr",
                "شرطة في الوسط مثل r_r",
                "نقطة في الوسط مثل r.r"
            )
        )
        root.addView(label("نمط التوليد"))
        root.addView(patternSpinner)

        amountInput = input("عدد المرشحات (حتى 500)", InputType.TYPE_CLASS_NUMBER).apply { setText("100") }
        root.addView(label("عدد الأسماء"))
        root.addView(amountInput)

        durationInput = input("مدة جلسة المراجعة بالدقائق", InputType.TYPE_CLASS_NUMBER).apply { setText("30") }
        root.addView(label("مدة جلسة المراجعة"))
        root.addView(durationInput)

        val generateButton = button("توليد قائمة الأسماء", accent) { generateList() }
        root.addView(generateButton)
        root.addView(space(14))
        root.addView(panelTitle("جلسة المراجعة"))

        statusView = text("أنشئ قائمة للبدء.", 14f, muted)
        root.addView(statusView)
        timerView = text("الوقت المتبقي: --:--", 22f, light, true)
        root.addView(timerView)
        progressView = text("التقدم: 0 / 0", 14f, muted)
        root.addView(progressView)

        startButton = button("بدء الجلسة", accent) { toggleSession() }
        root.addView(startButton)

        val controls = row()
        controls.addView(button("إيقاف مؤقت", Color.rgb(93, 109, 126)) { pauseSession() }, weightParams())
        controls.addView(button("استكمال", Color.rgb(33, 115, 88)) { resumeSession() }, weightParams())
        root.addView(controls)

        root.addView(space(14))
        root.addView(panelTitle("الاسم الحالي"))
        currentNameView = text("—", 28f, light, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(18), dp(12), dp(18))
            setBackgroundColor(panel)
        }
        root.addView(currentNameView)
        val copyRow = row()
        copyRow.addView(button("نسخ الاسم", accent) { copyCurrent() }, weightParams())
        copyRow.addView(button("التالي", Color.rgb(55, 82, 105)) { nextCandidate() }, weightParams())
        root.addView(copyRow)

        val statusRow = row()
        statusRow.addView(button("متاح ✓", Color.rgb(17, 120, 82)) { setCurrentStatus("متاح — تحقق يدوي") }, weightParams())
        statusRow.addView(button("محجوز", Color.rgb(151, 75, 65)) { setCurrentStatus("محجوز — تحقق يدوي") }, weightParams())
        root.addView(statusRow)

        root.addView(space(16))
        root.addView(panelTitle("القائمة المحفوظة"))
        root.addView(button("تصدير القائمة TXT", Color.rgb(55, 82, 105)) { exportList() })
        resultsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(resultsBox)
        root.addView(space(14))
        root.addView(text(
            "تنبيه: التطبيق يولّد المرشّحات ويحفظ مراجعتك محليًا. لا يتصل بواتساب ولا يفحص التوفر تلقائيًا. تحقّق من الاسم داخل إعدادات واتساب الرسمية ثم سجّل النتيجة هنا.",
            13f, muted
        ))
    }

    private fun generateList() {
        val length = when (lengthSpinner.selectedItemPosition) {
            0 -> 3
            1 -> 4
            2 -> 5
            else -> customLength.text.toString().toIntOrNull() ?: 3
        }.coerceIn(3, 35)

        val requested = (amountInput.text.toString().toIntOrNull() ?: 100).coerceIn(1, 500)
        val mode = patternSpinner.selectedItemPosition
        val found = LinkedHashSet<String>()
        var attempts = 0
        val maxAttempts = requested * 60

        while (found.size < requested && attempts < maxAttempts) {
            attempts++
            val value = makeCandidate(length, mode)
            if (value.any { it in 'a'..'z' } && validUsername(value)) found.add(value)
        }

        candidates.clear()
        found.forEach { candidates.add(Candidate(it)) }
        currentIndex = 0
        remainingMs = 0L
        pauseSession()
        saveState()
        refreshUi()
        statusView.text = "تم إنشاء " + candidates.size + " اسمًا. ابدأ المراجعة اليدوية."
    }

    private fun makeCandidate(length: Int, mode: Int): String {
        val letters = "abcdefghijklmnopqrstuvwxyz"
        val alphaNum = "abcdefghijklmnopqrstuvwxyz0123456789"
        val all = alphaNum + "_."
        fun randomChars(size: Int, alphabet: String): String =
            buildString { repeat(size) { append(alphabet[Random.nextInt(alphabet.length)]) } }

        return when (mode) {
            1 -> randomChars(length, letters)
            2 -> "_" + randomChars(length - 1, alphaNum)
            3 -> {
                val chars = randomChars(length, alphaNum).toCharArray()
                chars[Random.nextInt(1, length - 1)] = '_'
                String(chars)
            }
            4 -> {
                val chars = randomChars(length, alphaNum).toCharArray()
                chars[Random.nextInt(1, length - 1)] = '.'
                String(chars)
            }
            else -> randomChars(length, all)
        }
    }

    private fun validUsername(value: String): Boolean {
        if (value.length !in 3..35) return false
        if (value.all { it in '0'..'9' }) return false
        return value.all { it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '.' }
    }

    private fun toggleSession() {
        if (running) {
            pauseSession()
        } else {
            resumeSession()
        }
    }

    private fun resumeSession() {
        if (candidates.isEmpty()) {
            statusView.text = "ولّد قائمة أولًا."
            return
        }
        if (remainingMs <= 0L) {
            val minutes = (durationInput.text.toString().toLongOrNull() ?: 30L).coerceIn(1L, 1440L)
            remainingMs = minutes * 60_000L
        }
        timer?.cancel()
        running = true
        startButton.text = "إيقاف الجلسة"
        statusView.text = "الجلسة نشطة. تحقّق من كل اسم يدويًا داخل واتساب."
        timer = object : CountDownTimer(remainingMs, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                remainingMs = millisUntilFinished
                timerView.text = "الوقت المتبقي: " + formatTime(millisUntilFinished)
                saveState()
            }

            override fun onFinish() {
                remainingMs = 0L
                running = false
                startButton.text = "بدء جلسة جديدة"
                timerView.text = "انتهى وقت الجلسة"
                statusView.text = "انتهت مدة المراجعة. يمكنك بدء جلسة جديدة."
                saveState()
            }
        }.start()
        refreshUi()
    }

    private fun pauseSession() {
        timer?.cancel()
        timer = null
        running = false
        if (::startButton.isInitialized) startButton.text = "استكمال الجلسة"
        if (::timerView.isInitialized && remainingMs > 0L) {
            timerView.text = "متوقف مؤقتًا: " + formatTime(remainingMs)
        }
        saveState()
        if (::progressView.isInitialized) refreshUi()
    }

    private fun nextCandidate() {
        if (candidates.isEmpty()) return
        if (currentIndex < candidates.lastIndex) currentIndex++ else currentIndex = 0
        saveState()
        refreshUi()
    }

    private fun setCurrentStatus(value: String) {
        if (candidates.isEmpty()) return
        candidates[currentIndex].status = value
        saveState()
        refreshUi()
        statusView.text = "تم حفظ الحالة محليًا: " + value
    }

    private fun copyCurrent() {
        if (candidates.isEmpty()) return
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("WAHUNT username", candidates[currentIndex].name))
        Toast.makeText(this, "تم نسخ " + candidates[currentIndex].name, Toast.LENGTH_SHORT).show()
    }

    private fun exportList() {
        if (candidates.isEmpty()) {
            Toast.makeText(this, "لا توجد قائمة لتصديرها", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, "wahunt-candidates.txt")
        }
        startActivityForResult(intent, 51)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 51 && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return
            try {
                contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
                    candidates.forEach { writer.write(it.name + "\t" + it.status + "\n") }
                }
                Toast.makeText(this, "تم تصدير القائمة", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this, "تعذر حفظ الملف", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun refreshUi() {
        if (!::currentNameView.isInitialized) return
        val current = candidates.getOrNull(currentIndex)
        currentNameView.text = current?.name ?: "—"
        progressView.text = "التقدم: " + (if (candidates.isEmpty()) 0 else currentIndex + 1) + " / " + candidates.size
        if (!running && remainingMs <= 0L) timerView.text = "الوقت المتبقي: --:--"
        startButton.text = if (running) "إيقاف الجلسة" else if (remainingMs > 0L) "استكمال الجلسة" else "بدء الجلسة"

        resultsBox.removeAllViews()
        candidates.take(100).forEachIndexed { index, candidate ->
            val line = TextView(this).apply {
                text = (index + 1).toString() + ".  " + candidate.name + "    —    " + candidate.status
                textSize = 14f
                setTextColor(if (candidate.status.startsWith("متاح")) Color.rgb(78, 220, 154) else light)
                setPadding(dp(10), dp(9), dp(10), dp(9))
                setBackgroundColor(if (index % 2 == 0) panel else dark)
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                gravity = Gravity.CENTER_VERTICAL
            }
            resultsBox.addView(line)
        }
        if (candidates.size > 100) {
            resultsBox.addView(text("يتم عرض أول 100 اسم. القائمة الكاملة محفوظة ويمكن تصديرها.", 12f, muted))
        }
    }

    private fun saveState() {
        val array = JSONArray()
        candidates.forEach {
            array.put(JSONObject().put("name", it.name).put("status", it.status))
        }
        prefs.edit()
            .putString("candidates", array.toString())
            .putInt("cursor", currentIndex)
            .putLong("remaining", remainingMs)
            .apply()
    }

    private fun loadState() {
        val raw = prefs.getString("candidates", "[]") ?: "[]"
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                candidates.add(Candidate(item.optString("name"), item.optString("status", "بانتظار التحقق")))
            }
        } catch (_: Exception) {
            candidates.clear()
        }
        currentIndex = prefs.getInt("cursor", 0).coerceIn(0, maxOf(0, candidates.lastIndex))
        remainingMs = prefs.getLong("remaining", 0L).coerceAtLeast(0L)
    }

    private fun formatTime(ms: Long): String {
        val seconds = (ms / 1000L).coerceAtLeast(0L)
        return String.format(Locale.US, "%02d:%02d", seconds / 60L, seconds % 60L)
    }

    private fun spinner(items: List<String>): Spinner {
        return Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
    }

    private fun input(hintText: String, type: Int): EditText {
        return EditText(this).apply {
            hint = hintText
            inputType = type
            textSize = 15f
            setSingleLine(true)
            setTextColor(light)
            setHintTextColor(muted)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(panel)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
    }

    private fun label(value: String): TextView = text(value, 13f, muted).apply {
        setPadding(0, dp(9), 0, dp(5))
    }

    private fun panelTitle(value: String): TextView = text(value, 18f, light, true).apply {
        setPadding(0, dp(4), 0, dp(9))
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false): TextView {
        return TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(3), 0, dp(3))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
    }

    private fun button(value: String, color: Int, action: () -> Unit): Button {
        return Button(this).apply {
            text = value
            textSize = 13f
            setTextColor(Color.WHITE)
            setBackgroundTintList(android.content.res.ColorStateList.valueOf(color))
            setOnClickListener { action() }
            isAllCaps = false
            minHeight = dp(46)
        }
    }

    private fun row(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    private fun weightParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        }

    private fun space(height: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(height))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
