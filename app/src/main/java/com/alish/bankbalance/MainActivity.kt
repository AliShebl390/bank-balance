package com.alish.bankbalance

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal

class MainActivity : FragmentActivity() {
    private lateinit var store: Store
    private var tick by mutableIntStateOf(0)
    private var permAsked by mutableStateOf(false)
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> tick++ }

    private val askSms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permAsked = true
        if (store.notifyEachSms) requestNotifyIfNeeded()
        tick++
    }
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

    /** App lock: content stays hidden until fingerprint / screen lock succeeds. */
    private var unlocked by mutableStateOf(false)
    /** Set before opening our own pickers or settings, so coming back doesn't ask again. */
    private var keepUnlocked = false

    /** Shop whose category is being changed (dialog open while not null). */
    private var editShop by mutableStateOf<String?>(null)
    /** Backup file picked for restore, waiting for confirmation. */
    private var pendingRestore by mutableStateOf<Uri?>(null)

    private val exportDoc = registerForActivityResult(CreateDocument("application/json")) { uri ->
        if (uri == null) return@registerForActivityResult
        val ok = runCatching {
            contentResolver.openOutputStream(uri, "wt")!!.use { it.write(store.exportJson().toByteArray()) }
        }.isSuccess
        toast(if (ok) "اتحفظت النسخة الاحتياطية" else "ماعرفتش أحفظ الملف")
    }

    private val importDoc = registerForActivityResult(OpenDocument()) { uri -> if (uri != null) pendingRestore = uri }

    private val authenticators = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    private fun canAuthenticate() =
        BiometricManager.from(this).canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS

    private fun authenticate(title: String, onOk: () -> Unit) {
        if (!canAuthenticate()) {
            toast("مفيش بصمة أو قفل شاشة متسجل على الموبايل")
            return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(authenticators).build())
    }

    private fun unlock() {
        // If the phone has no fingerprint or screen lock any more, don't lock the user out.
        if (!canAuthenticate()) { unlocked = true; return }
        authenticate("افتح رصيدي") { unlocked = true }
    }

    /** Opens one of our own screens (picker, settings) without locking on return. */
    private fun launchOwn(block: () -> Unit) { keepUnlocked = true; block() }

    private fun hasSms(): Boolean = listOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        .all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

    private fun requestSms() = askSms.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS))

    private fun requestNotifyIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = Store(this)
        store.prefs.registerOnSharedPreferenceChangeListener(listener)
        // One permission dialog at a time: notifications are asked after the SMS answer.
        if (!hasSms()) requestSms() else if (store.notifyEachSms) requestNotifyIfNeeded()
        setContent {
            val scheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = scheme) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    if (store.lockEnabled && !unlocked) LockScreen() else Screen(tick)
                    Dialogs()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        keepUnlocked = false
        if (store.lockEnabled && !unlocked) unlock()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !keepUnlocked) unlocked = false
    }

    override fun onResume() {
        super.onResume()
        tick++
        BalanceWidget.updateAll(this)
    }

    override fun onDestroy() {
        store.prefs.unregisterOnSharedPreferenceChangeListener(listener)
        super.onDestroy()
    }

    private fun openAppInfo() = launchOwn {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    @Composable
    private fun LockScreen() {
        Scaffold { pad ->
            Column(
                Modifier.fillMaxSize().padding(pad).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("رصيدي مقفول", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { unlock() }) { Text("افتح بالبصمة") }
            }
        }
    }

    /** Category picker and restore confirmation; shown over whatever screen is open. */
    @Composable
    private fun Dialogs() {
        editShop?.let { shop ->
            val current = remember(shop, tick) { Categories.of(shop, store.categoryOverrides()) }
            AlertDialog(
                onDismissRequest = { editShop = null },
                title = { Text(shop) },
                text = {
                    Column {
                        Text("اختار النوع (هيتطبق على كل عمليات المحل ده):", fontSize = 13.sp, color = Color.Gray)
                        Category.entries.filter { it.pickable }.forEach { c ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    store.setCategory(shop, c)
                                    editShop = null
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = c == current, onClick = null)
                                Text(c.label, Modifier.padding(8.dp))
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { editShop = null }) { Text("قفل") } },
            )
        }
        pendingRestore?.let { uri ->
            AlertDialog(
                onDismissRequest = { pendingRestore = null },
                title = { Text("استرجاع النسخة الاحتياطية") },
                text = { Text("ده هيمسح كل البيانات اللي على التطبيق دلوقتي ويحط مكانها اللي في الملف. متأكد؟") },
                confirmButton = {
                    TextButton(onClick = {
                        pendingRestore = null
                        val text = runCatching {
                            contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                        }.getOrNull()
                        if (text != null && store.importJson(text)) {
                            BalanceWidget.updateAll(this@MainActivity)
                            toast("البيانات رجعت")
                        } else {
                            toast("الملف ده مش نسخة احتياطية من رصيدي")
                        }
                    }) { Text("استرجع") }
                },
                dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("إلغاء") } },
            )
        }
    }

    private class HoldRow(name: String, amount: String) {
        var name by mutableStateOf(name)
        var amount by mutableStateOf(amount)
    }

    @Composable
    private fun Screen(tick: Int) {
        val ledger = remember(tick) { store.ledger() }
        val hold = remember(tick) { store.hold }
        val granted = remember(tick) { hasSms() }
        val totals = remember(tick) { store.totals() }
        val pending = remember(tick) { store.pendingRemits() }
        var message by remember { mutableStateOf<String?>(null) }
        var syncing by remember { mutableStateOf(false) }
        var samples by remember { mutableStateOf<List<Samples.Sample>?>(null) }
        var scanning by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()

        Scaffold { pad ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { Text("رصيدي", fontSize = 24.sp, fontWeight = FontWeight.Bold) }

                item { Summary(ledger, hold) }

                if (pending.isNotEmpty()) item { PendingRemits(pending) }

                if (!granted) item { PermissionNote(permAsked) }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !syncing,
                            onClick = {
                                if (!hasSms()) { requestSms(); return@OutlinedButton }
                                syncing = true
                                scope.launch {
                                    val r = withContext(Dispatchers.IO) { runCatching { BankSms.sync(this@MainActivity) } }
                                    syncing = false
                                    message = when (val res = r.getOrNull()) {
                                        is BankSms.SyncResult.Done -> "تمت المزامنة: ${res.applied} رسالة"
                                        BankSms.SyncResult.NoBalanceMessage -> "مالقيتش رسالة من البنك فيها \"المتاح\""
                                        null -> "حصلت مشكلة في قراءة الرسايل"
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (syncing) "جاري المزامنة…" else "مزامنة من الرسايل") }

                        OutlinedButton(
                            enabled = !scanning,
                            onClick = {
                                if (!hasSms()) { requestSms(); return@OutlinedButton }
                                scanning = true
                                scope.launch {
                                    val r = withContext(Dispatchers.IO) { runCatching { BankSms.unknownSamples(this@MainActivity) } }
                                    scanning = false
                                    samples = r.getOrNull()
                                    if (r.isFailure) message = "حصلت مشكلة في قراءة الرسايل"
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (scanning) "جاري البحث…" else "رسايل مش مفهومة") }

                        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                        samples?.let { list -> UnknownSamples(list) { samples = null } }
                    }
                }

                item { MonthSummary(totals) }

                item { SettingsSection(tick, ledger) { message = it } }

                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("آخر العمليات", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        TextButton(enabled = ledger.history.isNotEmpty(), onClick = {
                            BankSms.undo(this@MainActivity)
                            message = "اتلغت آخر عملية"
                        }) { Text("تراجع عن آخر عملية") }
                    }
                }

                if (ledger.history.isEmpty()) item { Text("لسه مفيش عمليات", color = Color.Gray) }
                items(ledger.history) { HistoryRow(it) }
            }
        }
    }

    @Composable
    private fun Summary(ledger: Ledger, hold: BigDecimal) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                val b = ledger.balance
                if (b == null) {
                    Text("في انتظار رسالة البنك", fontSize = 18.sp)
                } else {
                    val available = b.subtract(hold)
                    Text("المتاح بعد الحجز", fontSize = 14.sp)
                    Text(Money.full(available), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Text("الرصيد ${Money.full(b)} · محجوز ${Money.short(hold)}", fontSize = 14.sp)
                    Allowance.compute(available, store.salaryDay)?.let {
                        Text("تقدر تصرف ${Money.full(it.perDay)} في اليوم · ${it.daysLeft} يوم للمرتب", fontSize = 14.sp)
                    }
                }
                val t = store.lastUpdate
                if (t > 0) Text("آخر تحديث ${Money.time(t)}", fontSize = 12.sp, color = Color.Gray)
            }
        }
    }

    @Composable
    private fun MonthSummary(totals: Map<String, MonthTotals>) {
        val now = System.currentTimeMillis()
        val thisMonth = Totals.monthKey(now)
        val cal = java.util.Calendar.getInstance().apply { add(java.util.Calendar.MONTH, -1) }
        val lastMonth = Totals.monthKey(cal.timeInMillis)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("ملخص الشهر", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (totals.isEmpty()) {
                    Text("اضغط \"مزامنة من الرسايل\" عشان يتحسب من رسايلك القديمة.", color = Color.Gray)
                }
                val overrides = remember(tick) { store.categoryOverrides() }
                for (key in listOf(thisMonth, lastMonth)) {
                    val t = totals[key] ?: continue
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(Totals.monthName(key), fontWeight = FontWeight.Bold)
                        Text("صرفت ${Money.full(t.spent)} · دخلك ${Money.full(t.received)}", fontSize = 15.sp)
                        val groups = Categories.breakdown(t, overrides)
                        for (g in groups) CategoryRow(key, g)
                        // Spending saved before version 1.4 has no shop names: say how to split it.
                        val rest = t.spent.subtract(groups.fold(BigDecimal.ZERO) { s, g -> s.add(g.total) })
                        if (rest > BigDecimal("0.01")) {
                            Text(
                                "${Money.full(rest)} مش متقسمة لأنواع (من قبل التحديث). اضغط \"مزامنة من الرسايل\" عشان تتقسم.",
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                if (totals.isNotEmpty()) {
                    Text("اضغط على أي نوع عشان تشوف المحلات، وعلى المحل عشان تغيّر نوعه.", fontSize = 12.sp, color = Color.Gray)
                }
            }
        }
    }

    @Composable
    private fun CategoryRow(month: String, g: Categories.Group) {
        var open by remember(month, g.category) { mutableStateOf(false) }
        Column {
            Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 4.dp)) {
                Text((if (open) "▾ " else "▸ ") + g.category.label, modifier = Modifier.weight(1f))
                Text(Money.full(g.total), fontWeight = FontWeight.Bold)
            }
            if (open) {
                for ((shop, amount) in g.merchants) {
                    if (amount.signum() == 0) continue
                    val named = shop.isNotBlank() && !shop.startsWith("__")
                    val name = when {
                        shop == Categories.TRANSFER_KEY -> "تحويلات إنستاباي"
                        shop == Categories.FEE_KEY -> "رسوم التحويل"
                        shop.isBlank() -> "من غير اسم محل"
                        else -> shop
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .then(if (named) Modifier.clickable { editShop = shop } else Modifier)
                            .padding(start = 20.dp, top = 2.dp, bottom = 2.dp),
                    ) {
                        Text(name, fontSize = 13.sp, color = if (named) MaterialTheme.colorScheme.primary else Color.Gray, modifier = Modifier.weight(1f))
                        Text(Money.full(amount), fontSize = 13.sp, color = Color.Gray)
                    }
                }
            }
        }
    }

    @Composable
    private fun SettingsSection(tick: Int, ledger: Ledger, say: (String) -> Unit) {
        var balanceText by remember(tick) { mutableStateOf(ledger.balance?.toPlainString() ?: "") }
        val holds = remember(tick) {
            mutableStateListOf<HoldRow>().apply { store.holds().forEach { add(HoldRow(it.name, it.amount.toPlainString())) } }
        }
        var salaryText by remember(tick) { mutableStateOf(store.salaryDay.takeIf { it > 0 }?.toString() ?: "") }
        var alertText by remember(tick) { mutableStateOf(store.alertBelow?.toPlainString() ?: "") }
        val hide = remember(tick) { store.hideOnWidget }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الإعدادات", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                NumberField(balanceText, { balanceText = it }, "الرصيد الحالي (لو عايز تصلحه)")

                Text("الحجوزات", fontWeight = FontWeight.Bold)
                holds.forEachIndexed { i, h ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = h.name, onValueChange = { h.name = it }, label = { Text("الاسم") },
                            singleLine = true, modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = h.amount, onValueChange = { h.amount = it }, label = { Text("المبلغ") },
                            singleLine = true, modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        )
                        TextButton(onClick = { holds.removeAt(i) }) { Text("حذف") }
                    }
                }
                TextButton(onClick = { holds.add(HoldRow("", "")) }) { Text("+ إضافة حجز") }

                NumberField(salaryText, { salaryText = it }, "يوم المرتب (1-31)", KeyboardType.Number)
                NumberField(alertText, { alertText = it }, "نبهني لو المتاح نزل تحت")

                Button(onClick = {
                    val newBalance = if (balanceText.isBlank()) null else SmsParser.parseNumber(balanceText)
                    val newHolds = holds.filter { it.name.isNotBlank() || it.amount.isNotBlank() }.map { row ->
                        Hold(row.name.trim().ifEmpty { "حجز" }, SmsParser.parseNumber(row.amount) ?: BigDecimal("-1"))
                    }
                    val salary = if (salaryText.isBlank()) 0 else SmsParser.normalize(salaryText.trim()).toIntOrNull() ?: -1
                    val alert = if (alertText.isBlank()) null else SmsParser.parseNumber(alertText)
                    when {
                        balanceText.isNotBlank() && newBalance == null -> say("الرصيد: اكتب رقم صحيح")
                        newHolds.any { it.amount.signum() < 0 } -> say("الحجوزات: اكتب مبلغ صحيح")
                        salary !in 0..31 -> say("يوم المرتب: من 1 لـ 31")
                        alertText.isNotBlank() && alert == null -> say("التنبيه: اكتب رقم صحيح")
                        else -> {
                            store.setHolds(newHolds)
                            store.salaryDay = salary
                            store.alertBelow = alert
                            if (newBalance != null) BankSms.setBalance(this@MainActivity, newBalance)
                            if (alert != null) requestNotifyIfNeeded()
                            BalanceWidget.updateAll(this@MainActivity)
                            say("اتحفظ")
                        }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("حفظ") }

                HorizontalDivider()
                Text("الإشعارات", fontWeight = FontWeight.Bold)
                val notifySms = remember(tick) { store.notifyEachSms }
                SwitchRow(
                    "إشعار بالمتبقي بعد كل رسالة",
                    "أول ما رسالة البنك توصل، يجيلك إشعار بالمتاح بعد الحجز",
                    notifySms,
                ) { on ->
                    store.notifyEachSms = on
                    if (on) requestNotifyIfNeeded()
                }
                val alertOn = remember(tick) { store.alertEnabled }
                SwitchRow(
                    "تنبيه لو المتاح نزل",
                    store.alertBelow?.let { "لما المتاح بعد الحجز ينزل تحت ${Money.short(it)}" }
                        ?: "اكتب المبلغ فوق في \"نبهني لو المتاح نزل تحت\" واضغط حفظ",
                    alertOn,
                ) { on ->
                    store.alertEnabled = on
                    if (on) requestNotifyIfNeeded()
                }

                val readTap = remember(tick) { store.readTaptap }
                val access = remember(tick) { Remittances.hasAccess(this@MainActivity) }
                SwitchRow(
                    "مبلغ الحوالة من Taptap Send",
                    if (readTap && !access) "محتاج إذن \"الوصول للإشعارات\": اضغط الزرار تحت"
                    else "لما توصل حوالة من غير مبلغ، ياخد المبلغ من إشعار Taptap Send بتاع التسليم",
                    readTap,
                ) { on ->
                    store.readTaptap = on
                    if (on && !Remittances.hasAccess(this@MainActivity)) openListenerSettings()
                }
                if (readTap && !access) {
                    OutlinedButton(onClick = { openListenerSettings() }, modifier = Modifier.fillMaxWidth()) {
                        Text("افتح إذن الوصول للإشعارات")
                    }
                    Text(
                        "شغّل \"رصيدي\" هناك. التطبيق بيبص على إشعارات Taptap Send بس، وبياخد منها المبلغ وبس. " +
                            "لو الإذن مقفول: معلومات التطبيق ← ⋮ ← السماح بالإعدادات المقيدة.",
                        fontSize = 12.sp, color = Color.Gray,
                    )
                }
                val askRemit = remember(tick) { store.askRemit }
                val askMin = remember(tick) { store.askAfterMin }
                SwitchRow(
                    "اسألني عن مبلغ الحوالة",
                    "لو المبلغ مااتعرفش في $askMin ${if (askMin in 3..10) "دقايق" else "دقيقة"}، يجيلك إشعار تكتب فيه المبلغ",
                    askRemit,
                ) { on ->
                    store.askRemit = on
                    if (on) requestNotifyIfNeeded()
                }
                if (askRemit) {
                    var minText by remember { mutableStateOf(askMin.toString()) }
                    NumberField(minText, { v ->
                        minText = v
                        SmsParser.parseNumber(v)?.toInt()?.takeIf { it in 1..120 }?.let {
                            store.askAfterMin = it
                            Remittances.scheduleCheck(this@MainActivity)
                        }
                    }, "يستنى كام دقيقة قبل ما يسألك (من 1 لـ 120)", KeyboardType.Number)
                }

                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("إخفاء الرقم في الويدجت")
                        Text("اضغط على الرقم في الويدجت عشان يظهر شوية ويستخبى تاني", fontSize = 12.sp, color = Color.Gray)
                    }
                    Switch(checked = hide, onCheckedChange = {
                        store.hideOnWidget = it
                        BalanceWidget.updateAll(this@MainActivity)
                    })
                }

                HorizontalDivider()
                val lock = remember(tick) { store.lockEnabled }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("قفل التطبيق بالبصمة")
                        Text("التطبيق مش هيفتح غير ببصمتك أو قفل الشاشة", fontSize = 12.sp, color = Color.Gray)
                    }
                    Switch(checked = lock, onCheckedChange = { on ->
                        // Confirm it works before turning it on (or off), so nobody gets locked out.
                        authenticate(if (on) "تأكيد تشغيل القفل" else "تأكيد إلغاء القفل") {
                            store.lockEnabled = on
                            unlocked = true
                        }
                    })
                }

                HorizontalDivider()
                Text("نسخة احتياطية", fontWeight = FontWeight.Bold)
                Text(
                    "بتحفظ الرصيد والحجوزات والسجل وملخص الشهور والإعدادات في ملف على الموبايل. " +
                        "احتفظ بالملف في مكان آمن، لأن فيه رصيدك.",
                    fontSize = 12.sp, color = Color.Gray,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                        launchOwn { exportDoc.launch("rasidy-backup-$day.json") }
                    }) { Text("حفظ نسخة") }
                    OutlinedButton(onClick = {
                        launchOwn { importDoc.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
                    }) { Text("استرجاع نسخة") }
                }
            }
        }
    }

    /** Remittances still without an amount: type it here if the notification is gone. */
    @Composable
    private fun PendingRemits(list: List<PendingRemit>) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("حوالات مستنية المبلغ", fontWeight = FontWeight.Bold)
                Text(
                    "البنك ماكتبش المبلغ في الرسالة. لو Taptap Send بعت إشعار التسليم هيتسجل لوحده، أو اكتبه هنا.",
                    fontSize = 12.sp, color = Color.Gray,
                )
                for (p in list) {
                    var amount by remember(p.key) { mutableStateOf("") }
                    HorizontalDivider()
                    Text("حوالة ${Money.time(p.time)}")
                    NumberField(amount, { amount = it }, "المبلغ بالجنيه")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val v = SmsParser.parseNumber(amount)?.takeIf { it.signum() > 0 }
                            if (v == null) toast("اكتب المبلغ بالأرقام")
                            else if (Remittances.resolveKey(this@MainActivity, p.key, v)) toast("اتسجلت الحوالة")
                        }) { Text("سجّل") }
                        TextButton(onClick = { Remittances.dismiss(this@MainActivity, p.key) }) { Text("مش حوالة بالجنيه") }
                    }
                }
            }
        }
    }

    private fun openListenerSettings() = launchOwn {
        val detail = if (Build.VERSION.SDK_INT >= 30) {
            Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                android.content.ComponentName(this, Remittances.TaptapListener::class.java).flattenToString(),
            )
        } else null
        val general = Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        runCatching { startActivity(detail ?: general) }.onFailure { runCatching { startActivity(general) } }
    }

    @Composable
    private fun SwitchRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title)
                Text(hint, fontSize = 12.sp, color = Color.Gray)
            }
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }

    @Composable
    private fun NumberField(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType = KeyboardType.Decimal) {
        OutlinedTextField(
            value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = type), modifier = Modifier.fillMaxWidth(),
        )
    }

    @Composable
    private fun PermissionNote(asked: Boolean) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("التطبيق محتاج إذن الرسايل (SMS) عشان يقرا رسايل البنك.", fontWeight = FontWeight.Bold)
                if (asked) {
                    Text(
                        "لو الإذن مرفوض أو مش بيظهر: افتح معلومات التطبيق ← اضغط ⋮ فوق ← " +
                            "\"السماح بالإعدادات المقيدة\" (Allow restricted settings) ← " +
                            "وبعدين الأذونات ← الرسائل القصيرة SMS ← سماح."
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { requestSms() }) { Text("اسمح بالرسايل") }
                    OutlinedButton(onClick = { openAppInfo() }) { Text("معلومات التطبيق") }
                }
            }
        }
    }

    @Composable
    private fun UnknownSamples(list: List<Samples.Sample>, onClose: () -> Unit) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (list.isEmpty()) {
                    Text("كل رسايل البنك اللي فيها فلوس مفهومة، مفيش حاجة ناقصة.")
                } else {
                    Text(
                        "${list.size} نوع رسايل التطبيق مش فاهمها. أرقام الحساب والكارت والأسامي مستخبية. " +
                            "اضغط نسخ وابعتهم.",
                        fontWeight = FontWeight.Bold,
                    )
                    list.forEachIndexed { i, s -> Text("${i + 1}) ${s.text}  (×${s.count})", fontSize = 13.sp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (list.isNotEmpty()) Button(onClick = {
                        val text = list.mapIndexed { i, s -> "${i + 1}) ${s.text}  (×${s.count})" }.joinToString("\n\n")
                        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("رسايل البنك", text))
                        toast("اتنسخ")
                    }) { Text("نسخ") }
                    OutlinedButton(onClick = onClose) { Text("قفل") }
                }
            }
        }
    }

    @Composable
    private fun HistoryRow(e: Entry) {
        val shop = e.note?.takeIf { it.isNotBlank() }
        val category = remember(shop, tick) { shop?.let { Categories.of(it, store.categoryOverrides()) } }
        Column(if (shop != null) Modifier.clickable { editShop = shop } else Modifier) {
            Row(Modifier.fillMaxWidth()) {
                Text(
                    e.type.label + (shop?.let { " · $it" } ?: ""),
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                )
                Text(Money.time(e.time), fontSize = 12.sp, color = Color.Gray)
            }
            val parts = buildList {
                e.amount?.let { add("المبلغ ${Money.full(it)}") }
                e.fee?.let { add("رسوم ${Money.full(it)}") }
                add(e.balanceAfter?.let { "الرصيد بعدها ${Money.full(it)}" } ?: "الرصيد مش معروف لسه")
            }
            Text(parts.joinToString(" · "), fontSize = 14.sp)
            category?.let { Text("النوع: ${it.label}", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary) }
            e.diff?.let {
                Text(
                    "فرق ${Money.full(it)} عن حساب التطبيق (رسالة فاتت أو رسوم مش محسوبة) — الرصيد اتصلح",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
        }
    }
}
