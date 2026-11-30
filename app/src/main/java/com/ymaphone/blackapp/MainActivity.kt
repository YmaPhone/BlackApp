package com.ymaphone.blackapp

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.telephony.SmsManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("color_black_settings", Context.MODE_PRIVATE) }
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var locations: LocationManager
    private var currentLocation: Location? = null
    private var currentAddress = "המיקום עדיין לא עודכן"
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pageIsMap = false
    private var pendingAction: (() -> Unit)? = null

    private val black = Color.BLACK
    private val dark = Color.rgb(22, 22, 22)
    private val panel = Color.rgb(38, 38, 38)
    private val gray = Color.rgb(77, 77, 77)
    private val silver = Color.rgb(153, 153, 153)
    private val pale = Color.rgb(230, 230, 230)
    private val white = Color.WHITE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = black
        window.navigationBarColor = black
        locations = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        tts = TextToSpeech(this) { result ->
            ttsReady = result == TextToSpeech.SUCCESS
            if (ttsReady) tts?.language = Locale("he", "IL")
        }
        home()
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        io.shutdownNow()
        super.onDestroy()
    }

    private fun d(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun shape(color: Int, radius: Int = 18, border: Int? = null) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = d(radius).toFloat()
            if (border != null) setStroke(d(1), border)
        }

    private fun text(value: String, size: Float = 16f, color: Int = pale, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            gravity = Gravity.RIGHT
            textDirection = View.TEXT_DIRECTION_RTL
            if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setLineSpacing(d(3).toFloat(), 1f)
        }

    private fun gap(parent: LinearLayout, height: Int = 14) {
        parent.addView(View(this), LinearLayout.LayoutParams(1, d(height)))
    }

    private fun button(title: String, primary: Boolean = false, click: () -> Unit) =
        TextView(this).apply {
            text = title
            textSize = 15f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(if (primary) black else pale)
            background = shape(if (primary) pale else panel, 16, if (primary) null else gray)
            setPadding(d(12), d(12), d(12), d(12))
            minHeight = d(52)
            setOnClickListener { click() }
        }

    private fun page(title: String, back: Boolean = false): LinearLayout {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(d(20), d(20), d(20), d(30))
            setBackgroundColor(black)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        header.addView(text(title, 25f, white, true), LinearLayout.LayoutParams(0, -2, 1f))
        if (back) header.addView(button("חזרה") { home() }, LinearLayout.LayoutParams(d(88), d(44)))
        content.addView(header)
        gap(content, 16)
        return content
    }

    private fun show(content: LinearLayout) {
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(black)
            addView(content, ViewGroup.LayoutParams(-1, -2))
        }
        setContentView(scroll)
    }

    private fun card(parent: LinearLayout, child: View) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = shape(dark, 20, panel)
            setPadding(d(16), d(16), d(16), d(16))
            addView(child, LinearLayout.LayoutParams(-1, -2))
        }
        parent.addView(box, LinearLayout.LayoutParams(-1, -2))
    }

    private fun home() {
        pageIsMap = false
        val root = page("צבע שחור")
        root.addView(text("עזרה מהירה במצב חירום", 15f, silver))
        gap(root, 22)

        val sos = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val help = TextView(this).apply {
            text = "!"
            textSize = 112f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(white)
            gravity = Gravity.CENTER
            contentDescription = "כפתור עזרה למצבי חירום"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(black)
                setStroke(d(3), pale)
            }
            elevation = d(10).toFloat()
            setOnClickListener { startEmergency() }
        }
        sos.addView(help, LinearLayout.LayoutParams(d(218), d(218)))
        gap(sos, 16)
        sos.addView(text("לחיצה לקבלת עזרה", 18f, white, true))
        sos.addView(text("הודעה לאנשי הקשר וחיוג למספר שהוגדר", 13f, silver))
        root.addView(sos)
        gap(root, 24)

        val addressBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text("המיקום הנוכחי שלך", 17f, white, true))
            gap(this, 8)
            addView(text(currentAddress, 16f))
            gap(this, 12)
            addView(button("פתיחת תפריט מיקום ומפה", true) { openMap() })
        }
        card(root, addressBox)
        gap(root, 14)

        val number = prefs.getString("call_number", "").orEmpty().ifBlank { "טרם הוגדר" }
        val contacts = recipients().size
        val settingsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text("הגדרות חירום", 17f, white, true))
            gap(this, 6)
            addView(text("מספר לחיוג: $number\nאנשי קשר לקבלת SMS: $contacts", 14f, silver))
            gap(this, 12)
            addView(button("הגדרת מספר ואנשי קשר") { settings() })
        }
        card(root, settingsBox)
        gap(root, 18)
        root.addView(text("מומלץ להגדיר ולבדוק מראש את המספרים ואת הרשאות המכשיר.", 12f, gray))
        show(root)
    }

    private fun openMap() {
        pageIsMap = true
        if (!hasLocation()) {
            permissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1) {
                getLocation { mapPage() }
            }
        } else {
            mapPage()
            getLocation { if (pageIsMap) mapPage() }
        }
    }

    private fun mapPage() {
        pageIsMap = true
        val root = page("המיקום הנוכחי", true)
        root.addView(text("הכתובת המדויקת שלך", 14f, silver))
        gap(root, 8)
        card(root, text(currentAddress, 22f, white, true))
        gap(root, 12)
        root.addView(button("עדכון מיקום עכשיו", true) {
            permissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1) {
                getLocation { mapPage() }
            }
        })
        gap(root, 18)
        root.addView(text("מפה בגווני שחור", 17f, white, true))
        gap(root, 8)

        val loc = currentLocation
        if (loc == null) {
            card(root, text("עדיין אין נתוני מיקום. לחץ על עדכון מיקום כדי לקבל כתובת ולהציג מפה.", 14f, silver))
        } else {
            val lat = String.format(Locale.US, "%.6f", loc.latitude)
            val lon = String.format(Locale.US, "%.6f", loc.longitude)
            val html = """
                <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                <link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.css">
                <style>html,body,#map{height:100%;margin:0;background:#111}.leaflet-control-attribution{background:#000b!important;color:#aaa!important}.leaflet-control-attribution a{color:#ddd!important}</style>
                </head><body><div id="map"></div><script src="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.js"></script>
                <script>
                try {
                  const m=L.map('map',{zoomControl:true}).setView([$lat,$lon],18);
                  L.tileLayer('https://{s}.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}{r}.png',{subdomains:'abcd',maxZoom:20,attribution:'&copy; OpenStreetMap &copy; CARTO'}).addTo(m);
                  L.marker([$lat,$lon]).addTo(m).bindPopup('המיקום שלך').openPopup();
                } catch(e) { document.body.innerHTML='<div style="color:white;padding:20px;font-family:sans-serif">לא ניתן לטעון מפה. השתמש בכפתור פתיחת מפה חיצונית.</div>'; }
                </script></body></html>
            """.trimIndent()
            val web = WebView(this).apply {
                setBackgroundColor(dark)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadsImagesAutomatically = true
                webViewClient = WebViewClient()
                loadDataWithBaseURL("https://cdn.jsdelivr.net/", html, "text/html", "UTF-8", null)
            }
            root.addView(web, LinearLayout.LayoutParams(-1, d(350)))
            gap(root, 8)
            root.addView(button("פתיחת המפה באפליקציית מפות", false) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lon")))
                } catch (_: Exception) { toast("לא ניתן לפתוח מפה חיצונית") }
            })
            gap(root, 8)
            root.addView(text("המפה אינה דורשת מפתח API. נדרשת גישה לאינטרנט. © OpenStreetMap, CARTO", 11f, gray))
        }
        gap(root, 14)
        root.addView(button("חזרה למסך הראשי") { home() })
        show(root)
    }

    private fun settings() {
        pageIsMap = false
        val root = page("הגדרות חירום", true)
        root.addView(text("המספר שאליו האפליקציה תחייג", 15f, white, true))
        gap(root, 6)
        val phone = edit(prefs.getString("call_number", "").orEmpty(), "מספר טלפון", android.text.InputType.TYPE_CLASS_PHONE, false)
        root.addView(phone, LinearLayout.LayoutParams(-1, d(54)))
        gap(root, 16)

        root.addView(text("אנשי קשר לקבלת SMS (נפרד ממספר החיוג)", 15f, white, true))
        gap(root, 6)
        root.addView(text("אפשר להוסיף כמה נמענים, אחד בכל שורה. כתוב שם|מספר או רק מספר. לדוגמה:\\nאמא|0501234567\\nאבא|0527654321", 12f, silver))
        gap(root, 6)
        val contactField = edit(prefs.getString("recipients", "").orEmpty(), "אמא|0501234567", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE, true)
        root.addView(contactField, LinearLayout.LayoutParams(-1, d(110)))
        gap(root, 16)

        root.addView(text("נוסח הודעת החירום", 15f, white, true))
        gap(root, 6)
        root.addView(text("משתנים זמינים: {address}, {lat}, {lon}, {map}", 12f, silver))
        gap(root, 6)
        val defaultMessage = "אני זקוק/ה לעזרה. המיקום שלי: {address}\nמפה: {map}"
        val messageField = edit(prefs.getString("message_template", defaultMessage).orEmpty(), defaultMessage, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE, true)
        root.addView(messageField, LinearLayout.LayoutParams(-1, d(140)))
        gap(root, 20)

        root.addView(button("שמירת ההגדרות", true) {
            val clean = cleanPhone(phone.text.toString())
            val invalidPhone = clean.isNotBlank() && clean.filter { it.isDigit() }.length < 4
            val badLine = contactField.text.toString().lines().any { line ->
                line.isNotBlank() && cleanPhone(line.substringAfter("|", line)).filter { it.isDigit() }.length < 7
            }
            when {
                invalidPhone -> toast("מספר החיוג קצר מדי")
                badLine -> toast("בדוק את מספרי הטלפון של אנשי הקשר")
                else -> {
                    prefs.edit()
                        .putString("call_number", clean)
                        .putString("recipients", contactField.text.toString().trim())
                        .putString("message_template", messageField.text.toString().trim().ifBlank { defaultMessage })
                        .apply()
                    toast("ההגדרות נשמרו")
                    home()
                }
            }
        })
        gap(root, 10)
        root.addView(text("יש לבדוק מראש שהמכשיר תומך בשיחות וב-SMS ושכל המספרים נכונים.", 11f, gray))
        show(root)
    }

    private fun edit(value: String, hintText: String, input: Int, multiline: Boolean) =
        EditText(this).apply {
            setText(value)
            hint = hintText
            textSize = 15f
            setTextColor(white)
            setHintTextColor(silver)
            inputType = input
            if (multiline) {
                minLines = 3
                gravity = Gravity.TOP or Gravity.RIGHT
            } else {
                setSingleLine(true)
                gravity = Gravity.CENTER_VERTICAL or Gravity.LEFT
            }
            background = shape(panel, 14, gray)
            setPadding(d(14), d(12), d(14), d(12))
        }

    private fun startEmergency() {
        val number = cleanPhone(prefs.getString("call_number", "").orEmpty())
        if (number.filter { it.isDigit() }.length < 4) {
            AlertDialog.Builder(this).setTitle("צריך להגדיר מספר לחיוג")
                .setMessage("הגדר מספר טלפון בהגדרות לפני השימוש בכפתור החירום.")
                .setNegativeButton("ביטול", null)
                .setPositiveButton("פתיחת הגדרות") { _, _ -> settings() }.show()
            return
        }
        permissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.CALL_PHONE, Manifest.permission.SEND_SMS), 2) {
            getLocation { emergencyConfirmation(number) }
        }
    }

    private fun emergencyConfirmation(number: String) {
        val list = recipients()
        val map = currentLocation?.let { "https://maps.google.com/?q=${it.latitude},${it.longitude}" }
        val locationWarning = if (currentLocation == null) "\n\nלא התקבל מיקום עדכני; לא יישלח SMS עם מיקום." else ""
        val details = "לאחר האישור יישלח SMS ל-${list.size} אנשי קשר ותופעל שיחה למספר $number.\n\nמיקום: $currentAddress\n${map ?: ""}$locationWarning\n\nלהמשיך?"
        AlertDialog.Builder(this).setTitle("אישור פעולת חירום").setMessage(details)
            .setNegativeButton("ביטול", null)
            .setPositiveButton("שליחת הודעות וחיוג") { _, _ -> doEmergency(number) }.show()
    }

    private fun doEmergency(number: String) {
        val loc = currentLocation
        if (loc == null) {
            AlertDialog.Builder(this).setTitle("לא התקבל מיקום")
                .setMessage("כדי למנוע שליחת מיקום שגוי, לא יישלח SMS. אפשר לחייג ללא מיקום.")
                .setNegativeButton("ביטול", null)
                .setPositiveButton("לחייג בכל זאת") { _, _ -> speakAndCall(number) }.show()
            return
        }
        val map = "https://maps.google.com/?q=${loc.latitude},${loc.longitude}"
        val template = prefs.getString("message_template", null) ?: "אני זקוק/ה לעזרה. המיקום שלי: {address}\nמפה: {map}"
        val sms = template.replace("{address}", currentAddress)
            .replace("{lat}", String.format(Locale.US, "%.6f", loc.latitude))
            .replace("{lon}", String.format(Locale.US, "%.6f", loc.longitude))
            .replace("{map}", map)

        var sent = 0
        var failed = 0
        val targets = recipients()
        try {
            val manager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) getSystemService(SmsManager::class.java) else null
            @Suppress("DEPRECATION")
            val smsManager = manager ?: SmsManager.getDefault()
            targets.forEach { target ->
                try {
                    val parts = smsManager.divideMessage(sms)
                    if (parts.size == 1) smsManager.sendTextMessage(target.second, null, sms, null, null)
                    else smsManager.sendMultipartTextMessage(target.second, null, parts, null, null)
                    sent++
                } catch (_: Exception) { failed++ }
            }
        } catch (_: Exception) { failed = targets.size }

        val status = when {
            targets.isEmpty() -> "לא הוגדרו אנשי קשר לקבלת SMS."
            failed == 0 -> "בקשת שליחת SMS נשלחה ל-$sent אנשי קשר."
            else -> "ניסיון שליחה: $sent הצליחו, $failed נכשלו."
        }
        toast(status)
        speakAndCall(number)
    }

    private fun speakAndCall(number: String) {
        val engine = tts
        if (engine == null || !ttsReady) {
            call(number)
            return
        }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit
            override fun onDone(id: String?) { runOnUiThread { call(number) } }
            @Deprecated("Deprecated in Android API")
            override fun onError(id: String?) { runOnUiThread { call(number) } }
        })
        val result = engine.speak("המיקום הנוכחי שלך: $currentAddress", TextToSpeech.QUEUE_FLUSH, null, "emergency-location")
        if (result == TextToSpeech.ERROR) call(number)
    }

    private fun call(number: String) {
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            permissions(arrayOf(Manifest.permission.CALL_PHONE), 3) { call(number) }
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:${Uri.encode(number)}")))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(number)}")))
                toast("נפתח החייגן; אשר את השיחה במכשיר")
            } catch (_: Exception) { toast("לא ניתן לפתוח את החייגן") }
        }
    }

    private fun permissions(needed: Array<String>, code: Int, action: () -> Unit) {
        val missing = needed.distinct().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) action() else {
            pendingAction = action
            requestPermissions(missing.toTypedArray(), code)
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        val action = pendingAction
        pendingAction = null
        val locationOk = hasLocation()
        val ok = when (code) {
            1 -> locationOk
            2 -> locationOk && checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED && checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
            3 -> checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
            else -> false
        }
        if (ok) action?.invoke() else toast("לא אושרו כל ההרשאות הדרושות לפעולה")
    }

    private fun hasLocation() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun getLocation(done: () -> Unit) {
        if (!hasLocation()) {
            toast("נדרשת הרשאת מיקום")
            done()
            return
        }
        val provider = try {
            when {
                locations.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                locations.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                else -> null
            }
        } catch (_: Exception) { null }
        if (provider == null) {
            toast("שירותי המיקום כבויים")
            done()
            return
        }
        val accept: (Location?) -> Unit = { found ->
            if (found != null) resolveAddress(found, done)
            else {
                val last = try { locations.getLastKnownLocation(provider) } catch (_: Exception) { null }
                if (last != null) resolveAddress(last, done) else {
                    toast("לא התקבל מיקום. בדוק GPS ונסה שוב.")
                    done()
                }
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                locations.getCurrentLocation(provider, CancellationSignal(), mainExecutor) { accept(it) }
            } else {
                @Suppress("DEPRECATION")
                val last = locations.getLastKnownLocation(provider)
                if (last != null) accept(last) else {
                    @Suppress("DEPRECATION")
                    locations.requestSingleUpdate(provider, object : LocationListener {
                        override fun onLocationChanged(location: Location) = accept(location)
                        @Deprecated("Deprecated in Android API") override fun onStatusChanged(p: String?, s: Int, b: Bundle?) = Unit
                        override fun onProviderEnabled(p: String) = Unit
                        override fun onProviderDisabled(p: String) = Unit
                    }, Looper.getMainLooper())
                }
            }
        } catch (_: Exception) {
            toast("לא ניתן לקבל מיקום כרגע")
            done()
        }
    }

    private fun resolveAddress(location: Location, done: () -> Unit) {
        currentLocation = location
        io.execute {
            val address = try {
                if (!Geocoder.isPresent()) null else {
                    val geocoder = Geocoder(this, Locale("he", "IL"))
                    @Suppress("DEPRECATION")
                    val found: List<Address>? = geocoder.getFromLocation(location.latitude, location.longitude, 3)
                    val item = found?.firstOrNull { !it.thoroughfare.isNullOrBlank() && !it.subThoroughfare.isNullOrBlank() }
                        ?: found?.firstOrNull { !it.thoroughfare.isNullOrBlank() }
                        ?: found?.firstOrNull()
                    if (item == null) null else {
                        val street = item.thoroughfare?.takeIf { it.isNotBlank() }
                        val number = item.subThoroughfare?.takeIf { it.isNotBlank() }
                        val city = (item.locality ?: item.subAdminArea ?: item.adminArea)?.takeIf { it.isNotBlank() }
                        val neighborhood = item.subLocality?.takeIf { it.isNotBlank() }
                        val line = listOfNotNull(street, number).joinToString(" ")
                        val parts = listOfNotNull(line.takeIf { it.isNotBlank() }, neighborhood, city).distinct()
                        when {
                            parts.isNotEmpty() -> parts.joinToString(", ")
                            !item.getAddressLine(0).isNullOrBlank() -> item.getAddressLine(0)
                            else -> null
                        }
                    }
                }
            } catch (_: Exception) { null }
            runOnUiThread {
                currentAddress = address ?: "לא התקבלה כתובת רחוב מדויקת; המיקום יישלח לפי GPS"
                done()
            }
        }
    }


    private fun recipients(): List<Pair<String, String>> =
        prefs.getString("recipients", "").orEmpty().lines().mapNotNull { line ->
            val value = line.trim()
            if (value.isBlank()) null else {
                val split = value.split("|", limit = 2)
                val name = if (split.size == 2) split[0].trim() else ""
                val num = cleanPhone(if (split.size == 2) split[1] else split[0])
                if (num.count { it.isDigit() } >= 7) name to num else null
            }
        }.distinctBy { it.second }

    private fun cleanPhone(value: String) = value.trim().replace(Regex("[^0-9+*#]"), "")
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
