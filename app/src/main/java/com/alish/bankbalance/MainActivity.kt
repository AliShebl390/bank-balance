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
import androidx.activity.ComponentActivity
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

class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private var tick by mutableIntStateOf(0)
    private var permAsked by mutableStateOf(false)
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> tick++ }

    private val askSms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permAsked = true
        tick++
    }
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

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
        if (!hasSms()) requestSms()
        setContent {
            val scheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = scheme) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Screen(tick)
                }
            }
        }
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

    private fun openAppInfo() = startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
    )

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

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
                for (key in listOf(thisMonth, lastMonth)) {
                    val t = totals[key] ?: continue
                    Column {
                        Text(Totals.monthName(key), fontWeight = FontWeight.Bold)
                        Text("صرفت ${Money.full(t.spent)} · دخلك ${Money.full(t.received)}", fontSize = 15.sp)
                        Text(
                            "بالكارت ${Money.full(t.card)} · دفع لحظي ${Money.full(t.pay)} · " +
                                "تحويلات ${Money.full(t.out)} · رسوم ${Money.full(t.fees)} · استرداد ${Money.full(t.refunds)}",
                            fontSize = 13.sp, color = Color.Gray,
                        )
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
            }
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
        Column {
            Row(Modifier.fillMaxWidth()) {
                Text(
                    e.type.label + (e.note?.let { " · $it" } ?: ""),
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
