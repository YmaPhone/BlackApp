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
import android.os.Handler
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.telephony.SmsManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("color_black_settings", Context.MODE_PRIVATE) }
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var locations: LocationManager
    private var currentLocation: Location? = null
    private var currentAddress = "המיקום עדיין לא עודכן"
    private var pendingAction: (() -> Unit)? = null
    private var mapView: MapView? = null
    private var locationMarker: Marker? = null
    private var locationRequestInProgress = false
    private val mainHandler = Handler(Looper.getMainLooper())

    private val black = Color.rgb(5, 5, 7)
    private val dark = Color.rgb(15, 15, 18)
    private val panel = Color.rgb(29, 29, 34)
    private val gray = Color.rgb(64, 64, 72)
    private val silver = Color.rgb(165, 165, 175)
    private val pale = Color.rgb(242, 242, 248)
    private val white = Color.WHITE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = black
        window.navigationBarColor = black
        locations = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        Configuration.getInstance().userAgentValue = packageName
        home()
    }

    override fun onDestroy() {
        mapView?.onDetach()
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
            isHapticFeedbackEnabled = true
            setOnClickListener {
                if (prefs.getBoolean("haptic_enabled", true)) {
                    vibrateIfEnabled()
                    performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                }
                click()
            }
        }

    private fun vibrateIfEnabled() {
        if (!prefs.getBoolean("haptic_enabled", true)) return
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (vibrator.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) vibrator.vibrate(VibrationEffect.createOneShot(65, VibrationEffect.DEFAULT_AMPLITUDE))
                else @Suppress("DEPRECATION") vibrator.vibrate(65)
            }
        } catch (_: Exception) {
            try { window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) } catch (_: Exception) { }
        }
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
            isHapticFeedbackEnabled = true
            setOnClickListener {
                if (prefs.getBoolean("haptic_enabled", true)) {
                    vibrateIfEnabled()
                    performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                }
                startEmergency()
            }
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
            addView(button("עדכון המיקום עכשיו", true) { getLocation { home() } })
        }
        card(root, addressBox)
        gap(root, 12)
        root.addView(button("פתיחת מפה של המיקום שלי") { mapScreen() })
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


    private fun mapScreen() {
        val root = page("המיקום שלי", true)
        root.addView(text("מפה חיה עם סימון המיקום הנוכחי", 14f, silver))
        gap(root, 10)
        val map = MapView(this).apply {
            setTileSource(org.osmdroid.tileprovider.tilesource.TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            isClickable = true
            isLongClickable = true
            isFocusable = true
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_POINTER_DOWN -> view.parent?.requestDisallowInterceptTouchEvent(true)
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> view.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
            controller.setZoom(15.5)
            setBuiltInZoomControls(false)
            setTilesScaledToDpi(true)
            setScrollableAreaLimitDouble(org.osmdroid.util.BoundingBox(33.5, 36.0, 29.0, 34.0))
            minZoomLevel = 6.0
            maxZoomLevel = 19.0
        }
        mapView?.onDetach()
        mapView = map
        val mapContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(dark, 18, gray)
            clipToOutline = true
            addView(map, LinearLayout.LayoutParams(-1, d(390)))
            addView(text("© OpenStreetMap contributors", 10f, silver).apply {
                gravity = Gravity.CENTER
                setPadding(d(8), d(6), d(8), d(6))
            })
        }
        root.addView(mapContainer, LinearLayout.LayoutParams(-1, -2))
        gap(root, 12)
        val addressLabel = text(currentAddress, 14f, white)
        root.addView(addressLabel)
        gap(root, 10)
        val mapControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        mapControls.addView(button("+", true) {
            map.controller.zoomIn()
        }, LinearLayout.LayoutParams(0, d(50), 1f).apply { marginEnd = d(6) })
        mapControls.addView(button("−", true) {
            map.controller.zoomOut()
        }, LinearLayout.LayoutParams(0, d(50), 1f).apply { marginEnd = d(6) })
        mapControls.addView(button("המיקום שלי", false) {
            requestPreciseLocation {
                getLocation { loc ->
                    addressLabel.text = currentAddress
                    if (loc != null) updateMapMarker(map)
                }
            }
        }, LinearLayout.LayoutParams(0, d(50), 1.5f))
        root.addView(mapControls)
        gap(root, 8)
        root.addView(button("עדכון מיקום מדויק", true) {
            requestPreciseLocation {
                getLocation { loc ->
                    addressLabel.text = currentAddress
                    if (loc != null) updateMapMarker(map)
                }
            }
        })
        gap(root, 8)
        root.addView(text("המפה מציגה את אזור ישראל. להפעלת מיקום מדויק יש לאשר הרשאת מיקום מדויקת ולהפעיל GPS.", 12f, silver))
        show(root)
        requestPreciseLocation {
            getLocation { loc ->
                addressLabel.text = currentAddress
                if (loc != null) updateMapMarker(map)
            }
        }
    }

    private fun updateMapMarker(map: MapView) {
        if (mapView !== map || isFinishing || isDestroyed) return
        val loc = currentLocation
        if (loc == null) {
            toast("לא התקבל מיקום. בדוק שה-GPS פעיל ונסה שוב.")
            return
        }
        val point = GeoPoint(loc.latitude, loc.longitude)
        map.controller.animateTo(point)
        map.controller.setZoom(17.0)
        locationMarker?.let { map.overlays.remove(it) }
        locationMarker = Marker(map).apply {
            position = point
            title = "המיקום הנוכחי שלך"
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        }
        locationMarker?.let { map.overlays.add(it) }
        map.invalidate()
        toast("המיקום עודכן במפה")
    }

    override fun onResume() {
        super.onResume()
        mapView?.onResume()
    }

    override fun onPause() {
        mapView?.onPause()
        super.onPause()
    }

    private fun settings() {
        val root = page("הגדרות חירום", true)
        root.addView(text("משוב רטט בלחיצה על כפתורים", 15f, white, true))
        gap(root, 6)
        root.addView(button(if (prefs.getBoolean("haptic_enabled", true)) "רטט בלחיצה: מופעל" else "רטט בלחיצה: כבוי") {
            prefs.edit().putBoolean("haptic_enabled", !prefs.getBoolean("haptic_enabled", true)).apply()
            settings()
        })
        gap(root, 8)
        root.addView(button("בדיקת רטט") { vibrateIfEnabled(); toast(if (prefs.getBoolean("haptic_enabled", true)) "נשלחה בקשת רטט. אם לא מרגישים, בדוק שהרטט במכשיר מופעל." else "הפעל תחילה את הרטט בהגדרות האפליקציה.") })
        gap(root, 18)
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
        root.addView(text("משתנים זמינים: {address}, {lat}, {lon}", 12f, silver))
        gap(root, 6)
        val defaultMessage = "אני זקוק/ה לעזרה. המיקום שלי: {address}\nקואורדינטות GPS: {lat}, {lon}\nאשמח שתתקשרו ל*5172"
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
        toast("התראת החירום הופעלה. מקבל מיקום ושולח הודעה…")
        vibrateIfEnabled()
        permissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.CALL_PHONE, Manifest.permission.SEND_SMS), 2) {
            val last = try {
                locations.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: locations.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            } catch (_: Exception) { null }
            if (last != null) {
                currentLocation = last
                currentAddress = "מיקום GPS: " + String.format(Locale.US, "%.6f", last.latitude) + ", " + String.format(Locale.US, "%.6f", last.longitude)
                doEmergency(number)
                getLocation { /* refresh location for next use */ }
            } else {
                getLocation { doEmergency(number) }
            }
        }
    }

    private fun doEmergency(number: String) {
        val loc = currentLocation
        if (loc == null) {
            AlertDialog.Builder(this).setTitle("לא התקבל מיקום")
                .setMessage("כדי למנוע שליחת מיקום שגוי, לא יישלח SMS. אפשר לחייג ללא מיקום.")
                .setNegativeButton("ביטול", null)
                .setPositiveButton("לחייג בכל זאת") { _, _ -> call(number) }.show()
            return
        }
        val template = prefs.getString("message_template", null) ?: "אני זקוק/ה לעזרה. המיקום שלי: {address}\nקואורדינטות GPS: {lat}, {lon}\nאשמח שתתקשרו ל*5172"
        var sms = template.replace("{address}", currentAddress)
            .replace("{lat}", String.format(Locale.US, "%.6f", loc.latitude))
            .replace("{lon}", String.format(Locale.US, "%.6f", loc.longitude))
            .replace("{map}", "")
        if (!sms.contains("אשמח שתתקשרו ל*5172")) sms += "\nאשמח שתתקשרו ל*5172"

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
        call(number)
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

    private fun hasPreciseLocation() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun requestPreciseLocation(action: () -> Unit) {
        if (hasPreciseLocation()) {
            action()
        } else {
            permissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1) {
                if (hasPreciseLocation()) action()
                else toast("כדי להציג מיקום מדויק, יש לבחור הרשאת מיקום מדויק בהגדרות האפליקציה.")
            }
        }
    }

    private fun getLocation(done: (Location?) -> Unit) {
        if (!hasPreciseLocation()) {
            toast("נדרשת הרשאת מיקום מדויק")
            done(null)
            return
        }
        if (locationRequestInProgress) {
            toast("עדכון מיקום כבר מתבצע, נסה שוב בעוד רגע")
            done(null)
            return
        }
        val providers = try {
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .filter { locations.isProviderEnabled(it) }
        } catch (_: Exception) { emptyList() }
        if (providers.isEmpty()) {
            toast("שירותי המיקום כבויים. הפעל GPS ונסה שוב.")
            done(null)
            return
        }
        locationRequestInProgress = true
        var completed = false
        val timeout = Runnable {
            if (!completed) {
                completed = true
                locationRequestInProgress = false
                toast("קבלת המיקום מתעכבת. בדוק GPS ונסה שוב.")
                if (!isFinishing && !isDestroyed) done(null)
            }
        }
        mainHandler.postDelayed(timeout, 15000L)
        fun finish(found: Location?) {
            if (completed) return
            completed = true
            mainHandler.removeCallbacks(timeout)
            locationRequestInProgress = false
            if (found != null && !isFinishing && !isDestroyed) {
                try {
                    resolveAddress(found) {
                        if (!isFinishing && !isDestroyed) done(currentLocation)
                    }
                } catch (_: Exception) {
                    currentLocation = found
                    currentAddress = "מיקום GPS: " + String.format(Locale.US, "%.6f", found.latitude) + ", " + String.format(Locale.US, "%.6f", found.longitude)
                    if (!isFinishing && !isDestroyed) done(found)
                }
            } else {
                if (!isFinishing && !isDestroyed) {
                    toast("לא התקבל מיקום חדש. בדוק שה-GPS פעיל ונסה שוב.")
                    done(null)
                }
            }
        }
        val requestProvider = providers.first()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                locations.getCurrentLocation(requestProvider, CancellationSignal(), mainExecutor) { result ->
                    if (result != null) finish(result)
                    else if (providers.size > 1) {
                        try {
                            locations.getCurrentLocation(providers[1], CancellationSignal(), mainExecutor) { finish(it) }
                        } catch (_: SecurityException) { finish(null) }
                        catch (_: Exception) { finish(null) }
                    } else finish(null)
                }
            } else {
                @Suppress("DEPRECATION")
                locations.requestSingleUpdate(requestProvider, object : LocationListener {
                    override fun onLocationChanged(location: Location) = finish(location)
                    @Deprecated("Deprecated in Android API") override fun onStatusChanged(p: String?, s: Int, b: Bundle?) = Unit
                    override fun onProviderEnabled(p: String) = Unit
                    override fun onProviderDisabled(p: String) = Unit
                }, Looper.getMainLooper())
            }
        } catch (_: SecurityException) {
            finish(null)
            toast("אין הרשאת מיקום מדויק")
        } catch (_: Exception) {
            finish(null)
        }
    }

    private fun resolveAddress(location: Location, done: () -> Unit) {
        if (isFinishing || isDestroyed) return
        currentLocation = location
        val coordinates = "מיקום GPS: " + String.format(Locale.US, "%.6f", location.latitude) + ", " + String.format(Locale.US, "%.6f", location.longitude)
        currentAddress = coordinates
        fun finish(address: String?) {
            runOnUiThread {
                currentAddress = address?.takeIf { it.isNotBlank() } ?: coordinates
                done()
            }
        }
        if (!Geocoder.isPresent()) { finish(null); return }
        try {
            io.execute {
                val address = try {
                    val geocoder = Geocoder(applicationContext, Locale("he", "IL"))
                    @Suppress("DEPRECATION")
                    val found = geocoder.getFromLocation(location.latitude, location.longitude, 3)
                    formatAddress(found, coordinates)
                } catch (_: Exception) { null }
                finish(address)
            }
        } catch (_: Exception) { finish(null) }
    }

    private fun formatAddress(found: List<Address>?, fallback: String): String {
        val item = found?.firstOrNull { !it.thoroughfare.isNullOrBlank() && !it.subThoroughfare.isNullOrBlank() }
            ?: found?.firstOrNull { !it.thoroughfare.isNullOrBlank() }
            ?: found?.firstOrNull() ?: return fallback
        val street = item.thoroughfare?.takeIf { it.isNotBlank() }
        val number = item.subThoroughfare?.takeIf { it.isNotBlank() }
        val neighborhood = item.subLocality?.takeIf { it.isNotBlank() }
        val city = (item.locality ?: item.subAdminArea ?: item.adminArea)?.takeIf { it.isNotBlank() }
        val line = listOfNotNull(street, number).joinToString(" ")
        val parts = listOfNotNull(line.takeIf { it.isNotBlank() }, neighborhood, city).distinct()
        return if (parts.isNotEmpty()) parts.joinToString(", ") else item.getAddressLine(0)?.takeIf { it.isNotBlank() } ?: fallback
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
