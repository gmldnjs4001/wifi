package com.wifimasterpro.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.ScanResult
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.ValueCallback
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private lateinit var wifiManager: WifiManager
    private lateinit var connectivityManager: ConnectivityManager
    private lateinit var assetLoader: WebViewAssetLoader
    private val scanExecutor = Executors.newSingleThreadExecutor()
    private val requestIds = AtomicLong(1000L)
    private val permissionRequestCode = 6021
    private val fileChooserRequestCode = 6022
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private val scanLock = Any()
    @Volatile private var lastScanRequestAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(7, 23, 43)
        window.navigationBarColor = Color.rgb(7, 23, 43)
        wifiManager = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        connectivityManager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        setupWebView()
        requestWifiPermissionsWithExplanation()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        assetLoader = WebViewAssetLoader.Builder()
            .setDomain("appassets.androidplatform.net")
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView = WebView(this).apply {
            setBackgroundColor(Color.rgb(244, 247, 251))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.loadsImagesAutomatically = true
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.allowFileAccess = false
            settings.allowContentAccess = true
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            settings.textZoom = 100
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    fileChooserCallback?.onReceiveValue(null)
                    fileChooserCallback = filePathCallback
                    return try {
                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "application/json"
                        }
                        startActivityForResult(intent, fileChooserRequestCode)
                        true
                    } catch (_: Exception) {
                        fileChooserCallback?.onReceiveValue(null)
                        fileChooserCallback = null
                        showToast("JSON 백업 파일을 선택할 수 없습니다.")
                        false
                    }
                }
            }
            webViewClient = object : WebViewClientCompat() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    return assetLoader.shouldInterceptRequest(request.url)
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (uri.host == "appassets.androidplatform.net" && uri.scheme == "https") return false
                    if (uri.scheme == "intent") {
                        try {
                            startActivity(Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME))
                        } catch (_: Exception) {
                            showToast("기기 설정에서 Wi-Fi 또는 위치 서비스를 직접 열어주세요.")
                        }
                        return true
                    }
                    return true
                }
            }
            addJavascriptInterface(NativeWifiBridge(this@MainActivity), "WifiMasterNative")
        }
        setContentView(webView)
        webView.loadUrl("https://appassets.androidplatform.net/assets/index.html")
    }

    private fun hasFineLocationPermission(): Boolean =
        ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun requestWifiPermissionsWithExplanation() {
        val permissions = mutableListOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        val missing = permissions.distinct().filter {
            ActivityCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) return
        android.app.AlertDialog.Builder(this)
            .setTitle("Wi-Fi 주변 검색 권한")
            .setMessage("현재 연결된 Wi-Fi 이름과 신호 세기, 주변 공유기 목록을 검색하려면 위치 및 주변 기기 권한이 필요합니다. 이 앱은 매장 네트워크 진단을 위해 기기에서 검색한 결과를 화면에 표시하며, 위치 정보를 별도 서버로 전송하지 않습니다. 권한을 허용하지 않아도 인터넷 속도 측정은 사용할 수 있습니다.")
            .setNegativeButton("나중에") { dialog, _ -> dialog.dismiss() }
            .setPositiveButton("권한 허용") { dialog, _ ->
                dialog.dismiss()
                ActivityCompat.requestPermissions(this, missing.toTypedArray(), permissionRequestCode)
            }
            .show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permissionRequestCode) {
            val granted = hasFineLocationPermission()
            showToast(if (granted) "Wi-Fi 검색 권한이 허용되었습니다." else "위치 권한이 없어 주변 Wi-Fi 자동 검색을 사용할 수 없습니다.")
            webView.post {
                webView.evaluateJavascript("window.dispatchEvent(new Event('nativeWifiRefresh'))", null)
            }
        }
    }

    @Deprecated("Deprecated in Android API; retained for WebView file chooser compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == fileChooserRequestCode) {
            val callback = fileChooserCallback
            fileChooserCallback = null
            callback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
        }
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) {
            webView.post { webView.evaluateJavascript("window.dispatchEvent(new Event('nativeWifiRefresh'))", null) }
        }
    }

    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        scanExecutor.shutdownNow()
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = null
        if (::webView.isInitialized) {
            webView.removeJavascriptInterface("WifiMasterNative")
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    private fun showToast(message: String) {
        runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
    }

    private fun isLocationEnabled(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                getSystemService(android.location.LocationManager::class.java).isLocationEnabled
            } else {
                @Suppress("DEPRECATION")
                Settings.Secure.getInt(contentResolver, Settings.Secure.LOCATION_MODE) != Settings.Secure.LOCATION_MODE_OFF
            }
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission", "WifiManagerPotentialLeak")
    private fun getActiveWifiInfo(): WifiInfo? {
        return try {
            val network = connectivityManager.activeNetwork
            val capabilities = network?.let { connectivityManager.getNetworkCapabilities(it) }
            val infoFromCapabilities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                capabilities?.transportInfo as? WifiInfo
            } else null
            infoFromCapabilities ?: wifiManager.connectionInfo
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    @SuppressLint("MissingPermission", "WifiManagerPotentialLeak")
    private fun buildCurrentWifiInfo(): JSONObject {
        val output = JSONObject()
        val fineGranted = hasFineLocationPermission()
        val locationOn = isLocationEnabled()
        val activeNetwork = connectivityManager.activeNetwork
        val capabilities = activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) }
        val wifiInfo = getActiveWifiInfo()
        val wifiEnabled = try { wifiManager.isWifiEnabled } catch (_: Exception) { false }
        val networkConnected = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val infoConnected = wifiInfo != null && wifiInfo.networkId != -1
        val wifiAssociated = wifiEnabled && infoConnected
        val transport = when {
            networkConnected -> "wifi"
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "cellular"
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "ethernet"
            wifiAssociated -> "wifi"
            else -> "unknown"
        }
        val connected = transport == "wifi"
        val rawSsid = try { wifiInfo?.ssid?.removeSurrounding("\"")?.trim().orEmpty() } catch (_: Exception) { "" }
        val ssid = if (rawSsid.isBlank() || rawSsid.equals("<unknown ssid>", true)) "" else rawSsid
        val rssi = wifiInfo?.rssi?.takeIf { it in -100..-1 }
        val frequency = wifiInfo?.frequency?.takeIf { it > 0 }
        val linkSpeed = wifiInfo?.linkSpeed?.takeIf { it > 0 }
        val gateway = try {
            connectivityManager.getLinkProperties(activeNetwork)?.routes
                ?.firstOrNull { it.isDefaultRoute }?.gateway?.hostAddress.orEmpty()
        } catch (_: Exception) { "" }

        output.put("connected", connected)
        output.put("wifiConnected", wifiAssociated)
        output.put("transport", transport)
        output.put("ssid", if (wifiAssociated && fineGranted && locationOn) ssid else "")
        output.put("rssi", rssi ?: JSONObject.NULL)
        output.put("frequency", frequency ?: JSONObject.NULL)
        output.put("band", frequency?.let { bandFromFrequency(it) } ?: "")
        output.put("channel", frequency?.let { frequencyToChannel(it) } ?: JSONObject.NULL)
        output.put("linkSpeed", linkSpeed ?: JSONObject.NULL)
        output.put("gateway", gateway)
        output.put("wifiEnabled", wifiEnabled)
        output.put("permissionGranted", fineGranted)
        output.put("locationEnabled", locationOn)
        output.put("message", when {
            !fineGranted -> "주변 Wi-Fi 및 SSID 확인을 위해 위치 권한이 필요합니다."
            !locationOn -> "Wi-Fi 검색을 위해 휴대폰 위치 서비스를 켜주세요."
            wifiAssociated && ssid.isNotBlank() -> "현재 연결된 Wi-Fi 정보를 확인했습니다."
            wifiAssociated -> "Wi-Fi에는 연결되어 있지만 SSID가 Android에서 숨겨져 있습니다."
            transport == "cellular" -> "현재 인터넷 연결은 모바일 데이터입니다."
            else -> "현재 Wi-Fi 연결을 확인할 수 없습니다."
        })
        return output
    }

    private fun bandFromFrequency(frequency: Int): String = when (frequency) {
        in 2400..2500 -> "2.4GHz"
        in 4900..5899 -> "5GHz"
        in 5925..7125 -> "6GHz"
        else -> "기타"
    }

    private fun frequencyToChannel(frequency: Int): Int? = when (frequency) {
        in 2412..2472 -> (frequency - 2407) / 5
        2484 -> 14
        in 5000..5895 -> (frequency - 5000) / 5
        in 5955..7115 -> (frequency - 5950) / 5
        else -> null
    }

    private fun buildScanResultsJson(results: List<ScanResult>, status: String, fresh: Boolean, message: String): JSONObject {
        val nowMicros = SystemClock.elapsedRealtimeNanos() / 1_000L
        val networks = JSONArray()
        results.sortedByDescending { it.level }.take(60).forEach { result ->
            val frequency = result.frequency
            val ageSeconds = if (result.timestamp > 0L && nowMicros >= result.timestamp) {
                ((nowMicros - result.timestamp) / 1_000_000L).toInt()
            } else -1
            val row = JSONObject()
                .put("ssid", result.SSID.orEmpty())
                .put("bssid", result.BSSID.orEmpty())
                .put("frequency", frequency)
                .put("band", bandFromFrequency(frequency))
                .put("channel", frequencyToChannel(frequency) ?: JSONObject.NULL)
                .put("level", result.level)
                .put("rssi", result.level)
                .put("capabilities", result.capabilities.orEmpty())
                .put("security", securityLabel(result.capabilities.orEmpty()))
                .put("ageSeconds", ageSeconds)
            networks.put(row)
        }
        return JSONObject()
            .put("status", status)
            .put("fresh", fresh)
            .put("message", message)
            .put("scannedAt", System.currentTimeMillis())
            .put("count", networks.length())
            .put("networks", networks)
    }

    private fun securityLabel(capabilities: String): String {
        val caps = capabilities.uppercase(Locale.ROOT)
        return when {
            "WPA3" in caps -> "WPA3"
            "WPA2" in caps -> "WPA2"
            "WPA" in caps -> "WPA"
            "WEP" in caps -> "WEP"
            else -> "개방형/기타"
        }
    }

    @SuppressLint("MissingPermission")
    private fun performWifiScan(): JSONObject {
        if (!hasFineLocationPermission()) {
            return buildScanResultsJson(emptyList(), "permission_required", false, "주변 Wi-Fi 검색 권한이 없습니다. 검색 권한 허용을 눌러 위치 권한을 허용하세요.")
        }
        if (!isLocationEnabled()) {
            return buildScanResultsJson(emptyList(), "location_disabled", false, "휴대폰 위치 서비스를 켜야 주변 Wi-Fi 검색이 가능합니다.")
        }
        if (!wifiManager.isWifiEnabled) {
            return buildScanResultsJson(emptyList(), "wifi_disabled", false, "휴대폰 Wi-Fi가 꺼져 있습니다. Wi-Fi를 켜고 다시 검색하세요.")
        }

        val now = SystemClock.elapsedRealtime()
        synchronized(scanLock) {
            if (lastScanRequestAt > 0L && now - lastScanRequestAt < 30_000L) {
                val cached = try { wifiManager.scanResults } catch (_: Exception) { emptyList() }
                return buildScanResultsJson(cached, "throttled_cached", false, "배터리와 Android 검색 제한을 위해 최소 30초 간격을 적용했습니다. 최근 검색 결과를 표시합니다.")
            }
            lastScanRequestAt = now
        }

        val latch = CountDownLatch(1)
        val resultsUpdated = AtomicBoolean(false)
        val broadcastReceived = AtomicBoolean(false)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                broadcastReceived.set(true)
                resultsUpdated.set(intent?.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false) ?: false)
                latch.countDown()
            }
        }
        var registered = false
        val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(receiver, filter)
            }
            registered = true
            val scanStartedMicros = SystemClock.elapsedRealtimeNanos() / 1_000L
            val started = try { wifiManager.startScan() } catch (_: SecurityException) { false } catch (_: Exception) { false }
            if (!started) {
                val cached = try { wifiManager.scanResults } catch (_: Exception) { emptyList() }
                return buildScanResultsJson(cached, "scan_not_started_cached", false, "Android가 새 검색 요청을 받아들이지 않았습니다. 검색 제한 또는 기기 정책으로 최근 결과를 표시합니다.")
            }
            val completed = try { latch.await(12, TimeUnit.SECONDS) } catch (_: InterruptedException) { false }
            val results = try { wifiManager.scanResults } catch (_: Exception) { emptyList() }
            val freshResults = results.filter { it.timestamp >= scanStartedMicros }
            return when {
                completed && broadcastReceived.get() && resultsUpdated.get() && (results.isEmpty() || freshResults.isNotEmpty()) ->
                    buildScanResultsJson(freshResults, "success_live", true, "주변 Wi-Fi ${freshResults.size}개를 새로 검색했습니다.")
                completed && broadcastReceived.get() ->
                    buildScanResultsJson(results, "scan_not_updated", false, "Android 검색 결과가 갱신되지 않았거나 이전 검색 결과입니다. 최근 결과로 표시합니다.")
                else -> buildScanResultsJson(results, "timeout_cached", false, "새 검색이 12초 안에 완료되지 않았습니다. 최근 결과를 표시합니다.")
            }
        } catch (se: SecurityException) {
            return buildScanResultsJson(emptyList(), "permission_required", false, "Wi-Fi 검색 권한이 필요합니다. 위치 권한과 위치 서비스를 확인하세요.")
        } catch (e: Exception) {
            return buildScanResultsJson(emptyList(), "scan_failed", false, "Wi-Fi 검색 실패: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            if (registered) {
                try { unregisterReceiver(receiver) } catch (_: Exception) { }
            }
        }
    }

    inner class NativeWifiBridge(private val activity: Activity) {
        @JavascriptInterface
        fun getCurrentWifiInfo(): String = try {
            buildCurrentWifiInfo().toString()
        } catch (e: Exception) {
            JSONObject().put("connected", false).put("transport", "unknown")
                .put("ssid", "").put("message", e.message ?: "연결 정보를 확인하지 못했습니다.").toString()
        }

        @JavascriptInterface
        fun scanNearbyWifi(): String {
            if (!hasFineLocationPermission()) {
                return buildScanResultsJson(emptyList(), "permission_required", false, "주변 Wi-Fi 검색 권한이 필요합니다.").toString()
            }
            val requestId = requestIds.incrementAndGet()
            scanExecutor.execute {
                val result = performWifiScan()
                val payload = JSONObject.quote(result.toString())
                val script = "window.WifiMasterNativeScanComplete && window.WifiMasterNativeScanComplete($requestId, $payload);"
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && ::webView.isInitialized) webView.evaluateJavascript(script, null)
                }
            }
            return JSONObject().put("status", "pending").put("requestId", requestId).toString()
        }

        @JavascriptInterface
        fun requestWifiPermissions(): String {
            runOnUiThread { requestWifiPermissionsWithExplanation() }
            return JSONObject().put("status", "permission_requesting").toString()
        }

        @JavascriptInterface
        fun openWifiSettings(): String {
            runOnUiThread {
                try { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                catch (_: Exception) { showToast("설정 > Wi-Fi에서 연결을 확인하세요.") }
            }
            return "ok"
        }

        @JavascriptInterface
        fun openLocationSettings(): String {
            runOnUiThread {
                try { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                catch (_: Exception) { showToast("설정에서 위치 서비스를 켜주세요.") }
            }
            return "ok"
        }

        @JavascriptInterface
        fun saveFile(fileName: String, base64Data: String, mimeType: String): String {
            return try {
                if (base64Data.length > 30_000_000) throw IllegalArgumentException("파일 크기가 너무 큽니다.")
                val safeName = fileName.replace(Regex("[^가-힣a-zA-Z0-9._-]"), "_").take(100).ifBlank { "WiFi_MASTER_PRO_export.dat" }
                val bytes = android.util.Base64.decode(base64Data, android.util.Base64.DEFAULT)
                val savedName: String
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                        put(MediaStore.MediaColumns.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/WiFi MASTER PRO")
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("다운로드 폴더를 만들지 못했습니다.")
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: throw IllegalStateException("파일을 저장하지 못했습니다.")
                    savedName = safeName
                } else {
                    val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
                    val outDir = File(dir, "WiFi MASTER PRO").apply { mkdirs() }
                    File(outDir, safeName).writeBytes(bytes)
                    savedName = File(outDir, safeName).absolutePath
                }
                showToast("파일 저장 완료: $safeName")
                JSONObject().put("status", "saved").put("name", savedName).toString()
            } catch (e: Exception) {
                JSONObject().put("status", "failed").put("message", e.message ?: "파일 저장 실패").toString()
            }
        }

        @JavascriptInterface
        fun printPage(): String {
            runOnUiThread {
                try {
                    val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
                    val adapter = webView.createPrintDocumentAdapter("WiFi MASTER PRO 보고서")
                    printManager.print("WiFi MASTER PRO 보고서", adapter, PrintAttributes.Builder().build())
                } catch (e: Exception) {
                    showToast("PDF 인쇄 화면을 열지 못했습니다: ${e.message}")
                }
            }
            return "ok"
        }
    }
}
