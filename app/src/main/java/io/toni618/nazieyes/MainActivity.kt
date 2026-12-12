package io.toni618.nazieyes

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val bg = Color.rgb(9, 7, 10)
    private val cardColor = Color.rgb(24, 18, 23)
    private val accent = Color.rgb(199, 45, 73)
    private val soft = Color.rgb(218, 207, 212)
    private val muted = Color.rgb(151, 137, 145)
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var store: MessageStore
    private lateinit var engine: MeshEngine
    private lateinit var statusText: TextView
    private lateinit var peersBox: LinearLayout
    private lateinit var messagesBox: LinearLayout
    private lateinit var newsBox: LinearLayout
    private lateinit var chatPanel: LinearLayout
    private lateinit var newsPanel: LinearLayout
    private lateinit var voicePanel: LinearLayout
    private lateinit var nameInput: EditText
    private lateinit var roomInput: EditText
    private lateinit var messageInput: EditText
    private lateinit var callStatus: TextView
    private var pendingCallEndpoint: String? = null
    private var currentTab = "CHAT"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        store = MessageStore(this)
        val prefs = getSharedPreferences("eye_mesh", MODE_PRIVATE)
        val savedName = prefs.getString("display_name", null) ?: "Device-${(1000..9999).random()}".also { prefs.edit().putString("display_name", it).apply() }
        engine = MeshEngine(this, savedName, object : MeshEngine.Listener {
            override fun onStatus(text: String) = runOnUiThread { statusText.text = text }
            override fun onPeers(peers: List<Peer>) = runOnUiThread { renderPeers(peers) }
            override fun onConnectionRequest(endpointId: String, name: String, token: String) = runOnUiThread {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("درخواست اتصال امن")
                    .setMessage("دستگاه: $name\nکد تأیید: $token\n\nکد را با دستگاه مقابل مقایسه کن. فقط در صورت یکسان بودن هر دو کد، اتصال را بپذیر.")
                    .setPositiveButton("کد یکسان است؛ اتصال") { _, _ -> engine.acceptConnection(endpointId) }
                    .setNegativeButton("رد اتصال") { _, _ -> engine.rejectConnection(endpointId) }
                    .setCancelable(false).show()
            }
            override fun onMessage(message: ChatMessage) = runOnUiThread { if (message.room == roomInput.text.toString().trim().ifBlank { "general" }) renderMessages() }
            override fun onIncomingCall(endpointId: String, name: String, callId: String) = runOnUiThread {
                AlertDialog.Builder(this@MainActivity).setTitle("تماس صوتی")
                    .setMessage("$name می‌خواهد با تو تماس صوتی برقرار کند.")
                    .setPositiveButton("پاسخ") { _, _ -> if (hasPermission(Manifest.permission.RECORD_AUDIO)) engine.acceptCall(endpointId, callId) else { pendingCallEndpoint = endpointId; requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO_INCOMING); incomingCallId = callId } }
                    .setNegativeButton("رد") { _, _ -> engine.rejectCall(endpointId, callId) }.show()
            }
            override fun onCallState(text: String) = runOnUiThread { callStatus.text = text }
        })
        buildUi(savedName)
        renderMessages()
        renderNews(store.news(), "خبرهای ذخیره‌شده (حالت آفلاین)")
    }

    private fun buildUi(savedName: String) {
        val scroll = ScrollView(this).apply { isFillViewport = true; setBackgroundColor(bg) }
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(18), dp(18), dp(28)) }
        scroll.addView(page)
        setContentView(scroll)

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(10), dp(8), dp(16)) }
        val eye = ImageView(this).apply { setImageResource(R.drawable.ic_eye); layoutParams = LinearLayout.LayoutParams(dp(62), dp(62)) }
        header.addView(eye)
        val heading = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        heading.addView(text("EYE//MESH", 25, soft, true))
        heading.addView(text("OFFLINE PEER NETWORK  •  PRIVATE BY DESIGN", 9, muted, true))
        header.addView(heading)
        page.addView(header)

        val statusCard = card()
        statusText = text("آماده؛ برای شروع، مجوز دستگاه‌های نزدیک را بده.", 13, soft)
        statusCard.addView(text("NETWORK STATUS", 10, accent, true))
        statusCard.addView(statusText)
        page.addView(statusCard)

        val identity = card()
        identity.addView(text("شناسه و اتاق", 15, soft, true))
        nameInput = edit(savedName, "نام نمایشی دستگاه")
        roomInput = edit("general", "نام اتاق گروهی؛ در همه دستگاه‌ها یکسان باشد")
        identity.addView(nameInput)
        identity.addView(roomInput)
        val startRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        startRow.addView(button("START MESH") { startMesh() }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(6) })
        startRow.addView(button("STOP") { engine.stop() }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(6) })
        identity.addView(startRow)
        page.addView(identity)

        val peersCard = card()
        peersCard.addView(text("PEERS / دستگاه‌های متصل", 13, accent, true))
        peersBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        peersCard.addView(peersBox)
        peersCard.addView(text("هر دستگاه باید برنامه را باز و مش را روشن کند. برای تماس صوتی، دستگاه مقابل باید مستقیماً متصل باشد.", 11, muted))
        page.addView(peersCard)

        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf("CHAT", "NEWS", "VOICE").forEach { tab ->
            tabs.addView(button(tab) { currentTab = tab; showTab(tab) }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(8)) })
        }
        page.addView(tabs)

        val chatCard = card()
        chatPanel = chatCard
        chatCard.addView(text("GROUP CHAT  /  ${roomInput.text}", 13, accent, true))
        messagesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        chatCard.addView(messagesBox)
        messageInput = edit("", "پیام را بنویس…")
        chatCard.addView(messageInput)
        chatCard.addView(button("SEND MESSAGE") {
            val body = messageInput.text.toString().trim()
            val room = roomInput.text.toString().trim().ifBlank { "general" }
            engine.setRoom(room)
            if (body.isNotEmpty()) {
                engine.sendChat(room, body)
                messageInput.setText("")
                renderMessages()
            }
        })
        page.addView(chatCard)

        val newsCard = card()
        newsPanel = newsCard
        newsCard.addView(text("IRAN INTERNATIONAL  /  RSS CACHE", 13, accent, true))
        newsCard.addView(button("REFRESH NEWS (ONLINE)") { refreshNews() })
        newsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        newsCard.addView(newsBox)
        newsCard.addView(text("فقط فهرست عمومی RSS دریافت می‌شود؛ خبرها در SQLite محلی ذخیره می‌شوند تا بعداً آفلاین خوانده شوند.", 10, muted))
        page.addView(newsCard)

        val voiceCard = card()
        voicePanel = voiceCard
        voiceCard.addView(text("VOICE LINK", 13, accent, true))
        callStatus = text("برای تماس، از فهرست دستگاه‌های متصل دکمه CALL را بزن.", 12, soft)
        voiceCard.addView(callStatus)
        voiceCard.addView(button("END CALL") { engine.endCall() })
        page.addView(voiceCard)

        page.addView(text("No account • No secret server • No contact harvesting • No Xposed/root access", 10, muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(15), 0, 0) })
        roomInput.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) { engine.setRoom(roomInput.text.toString()); renderMessages() } }
        showTab("CHAT")
    }

    private fun showTab(tab: String) {
        if (!::chatPanel.isInitialized || !::newsPanel.isInitialized || !::voicePanel.isInitialized) return
        chatPanel.visibility = if (tab == "CHAT") View.VISIBLE else View.GONE
        newsPanel.visibility = if (tab == "NEWS") View.VISIBLE else View.GONE
        voicePanel.visibility = if (tab == "VOICE") View.VISIBLE else View.GONE
    }

    private fun startMesh() {
        nameInput.text.toString().trim().takeIf { it.isNotBlank() }?.let {
            getSharedPreferences("eye_mesh", MODE_PRIVATE).edit().putString("display_name", it).apply()
            engine.setDisplayName(it)
        }
        engine.setRoom(roomInput.text.toString())
        val required = meshPermissions()
        val missing = required.filterNot { hasPermission(it) }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), REQ_MESH) else engine.start()
    }

    private fun meshPermissions(): List<String> {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            permissions += Manifest.permission.BLUETOOTH_SCAN
            permissions += Manifest.permission.BLUETOOTH_CONNECT
            permissions += Manifest.permission.BLUETOOTH_ADVERTISE
        } else {
            permissions += Manifest.permission.ACCESS_FINE_LOCATION
            permissions += Manifest.permission.ACCESS_COARSE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= 33) permissions += Manifest.permission.NEARBY_WIFI_DEVICES
        return permissions
    }

    private fun hasPermission(permission: String): Boolean = Build.VERSION.SDK_INT < 23 || checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQ_MESH -> if (meshPermissions().all { hasPermission(it) }) engine.start() else toast("برای ارتباط آفلاین باید مجوز دستگاه‌های نزدیک را بدهی.")
            REQ_AUDIO -> {
                if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) pendingCallEndpoint?.let { engine.call(it); pendingCallEndpoint = null }
                else toast("مجوز میکروفون داده نشد.")
            }
            REQ_AUDIO_INCOMING -> {
                if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                    val endpoint = pendingCallEndpoint
                    val id = incomingCallId
                    if (endpoint != null && id != null) engine.acceptCall(endpoint, id)
                } else toast("مجوز میکروفون داده نشد.")
                pendingCallEndpoint = null; incomingCallId = null
            }
        }
    }

    private var incomingCallId: String? = null

    private fun renderPeers(peers: List<Peer>) {
        if (!::peersBox.isInitialized) return
        peersBox.removeAllViews()
        if (peers.isEmpty()) peersBox.addView(text("هنوز دستگاهی متصل نیست.", 12, muted))
        peers.forEach { peer ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(5), 0, dp(5)) }
            row.addView(text("●  ${peer.name}", 12, soft, true), LinearLayout.LayoutParams(0, dp(42), 1f))
            row.addView(button("CALL") {
                if (hasPermission(Manifest.permission.RECORD_AUDIO)) engine.call(peer.endpointId)
                else { pendingCallEndpoint = peer.endpointId; requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO) }
            }, LinearLayout.LayoutParams(dp(88), dp(40)))
            peersBox.addView(row)
        }
    }

    private fun renderMessages() {
        if (!::messagesBox.isInitialized) return
        messagesBox.removeAllViews()
        val room = if (::roomInput.isInitialized) roomInput.text.toString().trim().ifBlank { "general" } else "general"
        store.messages(room).forEach { message ->
            val timestamp = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.time))
            val line = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(8)); background = rounded(if (message.outgoing) Color.rgb(48, 22, 32) else Color.rgb(31, 26, 31), dp(10), if (message.outgoing) accent else Color.rgb(78, 64, 72)) }
            line.addView(text("${message.sender}  •  $timestamp", 10, muted, true))
            line.addView(text(message.body, 13, soft))
            messagesBox.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        }
    }

    private fun refreshNews() {
        toast("در حال دریافت فهرست خبرها…")
        worker.execute {
            try {
                val items = NewsFeed.fetch()
                store.saveNews(items)
                runOnUiThread { renderNews(store.news(), "آخرین دریافت آنلاین • ${items.size} خبر ذخیره شد") }
            } catch (error: Exception) {
                runOnUiThread { renderNews(store.news(), "اینترنت در دسترس نیست؛ نمایش حافظهٔ محلی") ; toast("دریافت خبر ناموفق بود؛ نسخهٔ ذخیره‌شده نمایش داده شد.") }
            }
        }
    }

    private fun renderNews(items: List<NewsItem>, label: String) {
        if (!::newsBox.isInitialized) return
        newsBox.removeAllViews()
        newsBox.addView(text(label, 10, muted))
        if (items.isEmpty()) newsBox.addView(text("هنوز خبری ذخیره نشده است. برای اولین دریافت به اینترنت وصل شو.", 12, soft))
        items.forEach { item ->
            val block = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(9), dp(8), dp(9), dp(8)); background = rounded(Color.rgb(30, 22, 28), dp(9), Color.rgb(73, 48, 59)) }
            block.addView(text(item.title, 13, soft, true))
            if (item.summary.isNotBlank()) block.addView(text(item.summary, 11, muted))
            block.addView(text(item.published, 9, accent))
            block.setOnClickListener { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url))) }.onFailure { toast("لینک باز نشد") } }
            newsBox.addView(block, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        }
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(13), dp(13), dp(13), dp(13))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(36, 23, 31), cardColor, Color.rgb(15, 12, 16))).apply {
            cornerRadius = dp(16).toFloat(); setStroke(dp(1), Color.rgb(77, 42, 55))
        }
        elevation = dp(7).toFloat()
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
    }

    private fun text(value: String, sp: Int, color: Int, bold: Boolean = false): TextView = TextView(this).apply {
        text = value; textSize = sp.toFloat(); setTextColor(color); if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
        setPadding(0, dp(3), 0, dp(3)); setLineSpacing(dp(2).toFloat(), 1f)
    }

    private fun edit(value: String, hintText: String): EditText = EditText(this).apply {
        setText(value); hint = hintText; textSize = 13f; setTextColor(soft); setHintTextColor(muted)
        setSingleLine(true); setPadding(dp(10), dp(8), dp(10), dp(8)); background = rounded(Color.rgb(13, 10, 14), dp(8), Color.rgb(79, 53, 65))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(7); bottomMargin = dp(5) }
    }

    private fun button(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label; textSize = 11f; isAllCaps = false; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif", Typeface.BOLD)
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(174, 36, 63), Color.rgb(91, 19, 39))).apply { cornerRadius = dp(10).toFloat(); setStroke(dp(1), Color.rgb(218, 79, 102)) }
        elevation = dp(4).toFloat(); setOnClickListener { action() }
    }

    private fun rounded(color: Int, radius: Int, stroke: Int): GradientDrawable = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat(); setStroke(dp(1), stroke) }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        runCatching { engine.stop() }
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQ_MESH = 410
        private const val REQ_AUDIO = 411
        private const val REQ_AUDIO_INCOMING = 412
    }
}
