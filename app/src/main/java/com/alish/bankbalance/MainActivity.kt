package com.alish.bankbalance

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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

class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private var tick by mutableIntStateOf(0)
    private var permAsked by mutableStateOf(false)
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> tick++ }

    private val askSms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permAsked = true
        tick++
    }

    private fun hasSms(): Boolean = listOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        .all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

    private fun requestSms() = askSms.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS))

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

    @Composable
    private fun Screen(tick: Int) {
        val ledger = remember(tick) { store.ledger() }
        val hold = remember(tick) { store.hold }
        val granted = remember(tick) { hasSms() }
        var balanceText by remember(tick) { mutableStateOf(ledger.balance?.toPlainString() ?: "") }
        var holdText by remember(tick) { mutableStateOf(hold.toPlainString()) }
        var message by remember { mutableStateOf<String?>(null) }
        var syncing by remember { mutableStateOf(false) }
        var samples by remember { mutableStateOf<List<Samples.Sample>?>(null) }
        var scanning by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()

        Scaffold { pad ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(pad),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { Text("رصيدي", fontSize = 24.sp, fontWeight = FontWeight.Bold) }

                item { Summary(ledger, hold) }

                if (!granted) item { PermissionNote(permAsked) }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = balanceText, onValueChange = { balanceText = it },
                            label = { Text("الرصيد الحالي") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = holdText, onValueChange = { holdText = it },
                            label = { Text("المبلغ المحجوز") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(onClick = {
                            val newHold = SmsParser.parseNumber(holdText)
                            val newBalance = if (balanceText.isBlank()) null else SmsParser.parseNumber(balanceText)
                            if (newHold == null || newHold.signum() < 0 || (balanceText.isNotBlank() && newBalance == null)) {
                                message = "اكتب رقم صحيح"
                                return@Button
                            }
                            store.hold = newHold
                            if (newBalance != null && (ledger.balance == null || newBalance.compareTo(ledger.balance) != 0)) {
                                store.save(ledger.setManual(newBalance, System.currentTimeMillis()))
                            }
                            BalanceWidget.updateAll(this@MainActivity)
                            message = "اتحفظ"
                        }, modifier = Modifier.fillMaxWidth()) { Text("حفظ") }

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

                        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

                        samples?.let { list -> UnknownSamples(list) { samples = null } }
                    }
                }

                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("آخر العمليات", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        TextButton(enabled = ledger.history.isNotEmpty(), onClick = {
                            store.save(ledger.undo())
                            BalanceWidget.updateAll(this@MainActivity)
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
    private fun Summary(ledger: Ledger, hold: java.math.BigDecimal) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                val b = ledger.balance
                if (b == null) {
                    Text("في انتظار رسالة البنك", fontSize = 18.sp)
                } else {
                    Text("المتاح بعد الحجز", fontSize = 14.sp)
                    Text(Money.full(b.subtract(hold)), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Text("الرصيد ${Money.full(b)} · محجوز ${Money.short(hold)}", fontSize = 14.sp)
                }
                val t = store.lastUpdate
                if (t > 0) Text("آخر تحديث ${Money.time(t)}", fontSize = 12.sp, color = Color.Gray)
            }
        }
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
                    Text("كل رسايل البنك مفهومة، مفيش حاجة ناقصة.")
                } else {
                    Text(
                        "${list.size} نوع رسايل التطبيق مش فاهمها. أرقام الحساب والكارت والأسامي مستخبية. " +
                            "اضغط نسخ وابعتهم.",
                        fontWeight = FontWeight.Bold,
                    )
                    list.forEachIndexed { i, s ->
                        Text("${i + 1}) ${s.text}  (×${s.count})", fontSize = 13.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (list.isNotEmpty()) Button(onClick = {
                        val text = list.mapIndexed { i, s -> "${i + 1}) ${s.text}  (×${s.count})" }.joinToString("\n\n")
                        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("رسايل البنك", text))
                        android.widget.Toast.makeText(this@MainActivity, "اتنسخ", android.widget.Toast.LENGTH_SHORT).show()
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
                Text(e.type.label, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(Money.time(e.time), fontSize = 12.sp, color = Color.Gray)
            }
            val parts = buildList {
                e.amount?.let { add("المبلغ ${Money.full(it)}") }
                e.fee?.let { add("رسوم ${Money.full(it)}") }
                add(e.balanceAfter?.let { "الرصيد بعدها ${Money.full(it)}" } ?: "الرصيد مش معروف لسه")
            }
            Text(parts.joinToString(" · "), fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
        }
    }
}
