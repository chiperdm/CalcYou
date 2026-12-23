package com.dmlabs.calcyou

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dmlabs.calcyou.currency.CurrencyCatalog
import com.dmlabs.calcyou.currency.CurrencyResult
import com.dmlabs.calcyou.currency.CurrencyRepository
import com.dmlabs.calcyou.currency.RateSnapshot
import com.dmlabs.calcyou.currency.RateStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.text.DateFormat
import java.text.DecimalFormatSymbols
import java.util.Date
import java.util.Locale

/** Separate saveable scopes retain amount, pair and original calculator/history sheet state. */
@Composable
fun CalcYouModes(viewModel: CalculatorViewModel) {
    var currency by rememberSaveable { mutableStateOf(false) }
    val holder = rememberSaveableStateHolder()
    val modeCue = rememberValueCue(if (currency) "currency" else "calculator")
    BackHandler(enabled = currency) { currency = false }
    // Switch the actual destination immediately. Animate only the new drawing;
    // no overlapping outgoing buttons, duplicate semantics, or delayed taps.
    Box(Modifier.fillMaxSize().graphicsLayer {
        alpha = (.82f + .18f * modeCue.value).coerceIn(.82f, 1f)
    }) {
        holder.SaveableStateProvider(if (currency) "currency" else "calculator") {
            if (currency) CurrencyScreen(onCalculator = { currency = false })
            else CalculatorScreen(viewModel, onCurrencies = { currency = true })
        }
    }
}

/** The two compact tab targets reuse the existing calculator toolbar, not another large bar. */
@Composable
internal fun CalcModeSwitcher(
    currency: Boolean,
    onCalculator: () -> Unit,
    onCurrencies: () -> Unit,
    labels: Boolean = false,
    single: Boolean = false,
) {
    val reduced = LocalCalcReducedMotion.current
    val calculatorTitle = stringResource(R.string.mode_calculator)
    val currencyTitle = stringResource(R.string.mode_currency)
    if (single && !currency) {
        FilledTonalIconButton(
            onClick = onCurrencies,
            modifier = Modifier.testTag("currency-mode-currency")
        ) { Icon(Icons.Default.CurrencyExchange, contentDescription = currencyTitle) }
        return
    }
    Row(
        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer)
            .selectableGroup().padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(false, true).forEach { mode ->
            val selected = mode == currency
            val title = if (mode) currencyTitle else calculatorTitle
            val color by animateColorAsState(
                if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                animationSpec = if (reduced) snap() else spring(dampingRatio = .86f, stiffness = 680f),
                label = "mode-color"
            )
            val emblemScale by animateFloatAsState(
                if (selected && !reduced) 1.08f else 1f,
                animationSpec = if (reduced) snap() else spring(dampingRatio = .67f, stiffness = 600f),
                label = "mode-emblem"
            )
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(color)
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .selectable(
                        selected = selected,
                        role = Role.Tab,
                        onClick = if (mode) onCurrencies else onCalculator
                    )
                    .semantics { contentDescription = title }
                    .testTag(if (mode) "currency-mode-currency" else "currency-mode-calculator")
                    .padding(horizontal = if (labels) 12.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                val ink = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                Icon(
                    if (mode) Icons.Default.CurrencyExchange else Icons.Default.Calculate, null,
                    Modifier.size(19.dp).graphicsLayer { scaleX = emblemScale; scaleY = emblemScale },
                    tint = ink
                )
                if (labels) {
                    Spacer(Modifier.width(6.dp))
                    Text(title, color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}

/** Small seam for deterministic UI checks with no real network. Production uses the verified repository. */
internal interface CurrencyUiSource {
    suspend fun cached(): RateSnapshot?
    suspend fun refresh(force: Boolean): CurrencyResult
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CurrencyScreen(onCalculator: () -> Unit, source: CurrencyUiSource? = null) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locale = configuration.locales[0] ?: Locale.getDefault()
    val repo = remember(context.applicationContext, source) {
        source ?: object : CurrencyUiSource {
            val repository = CurrencyRepository(context.applicationContext)
            override suspend fun cached() = repository.cached()
            override suspend fun refresh(force: Boolean) = repository.refresh(force)
        }
    }
    val scope = rememberCoroutineScope()
    var from by rememberSaveable { mutableStateOf("USD") }
    var to by rememberSaveable { mutableStateOf("KZT") }
    var amount by rememberSaveable { mutableStateOf("1") }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    var snapshot by remember { mutableStateOf<RateSnapshot?>(null) }
    var status by remember { mutableStateOf<RateStatus?>(null) }
    var loading by remember { mutableStateOf(true) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var swapped by remember { mutableStateOf(false) }
    val reduced = LocalCalcReducedMotion.current
    val haptic = LocalHapticFeedback.current

    suspend fun refresh(force: Boolean) {
        loading = true
        try {
            val result = repo.refresh(force)
            snapshot = result.snapshot
            status = result.status
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = if (snapshot == null) RateStatus.UNAVAILABLE else RateStatus.CACHED_ERROR
        } finally {
            loading = false
            now = System.currentTimeMillis()
        }
    }

    LaunchedEffect(repo) {
        try {
            snapshot = repo.cached()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A damaged cache is never shown as a rate. Refresh below can repair it.
        }
        refresh(false)
    }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60000L - now % 60000L)
        }
    }

    val activeSnapshot = snapshot
    val converted = remember(activeSnapshot, amount, from, to) {
        CurrencyAmount.parse(amount)?.let { activeSnapshot?.convert(it, from, to) }
    }
    val unitRate = remember(activeSnapshot, from, to) {
        activeSnapshot?.convert(BigDecimal.ONE, from, to)
    }
    val swapAngle by animateFloatAsState(
        targetValue = if (swapped) 180f else 0f,
        animationSpec = if (reduced) snap() else spring(dampingRatio = .68f, stiffness = 540f),
        label = "currency-swap"
    )
    fun swap() {
        val previous = from
        from = to
        to = previous
        swapped = !swapped
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    if (picking != null) {
        val role = picking
        CurrencyPicker(
            selected = if (role == "from") from else to,
            codes = CurrencyCatalog.majors + activeSnapshot?.rates?.keys.orEmpty(),
            available = activeSnapshot?.rates?.keys,
            locale = locale,
            onSelect = { code ->
                if (role == "from") from = code else to = code
            },
            onDismiss = { picking = null }
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp)) {
            val wide = (maxWidth >= 600.dp && maxHeight < maxWidth * 1.3f) || (maxWidth >= 420.dp && maxWidth > maxHeight * 1.2f)
            val labels = maxWidth >= 335.dp && configuration.fontScale < 1.35f
            val availableHeight = maxHeight
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CalcModeSwitcher(true, onCalculator, {}, labels = labels)
                }
                val details = @Composable {
                    Column(
                        Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CurrencyCard(
                            code = from,
                            title = stringResource(R.string.currency_send_amount),
                            value = CurrencyAmount.entry(amount, locale),
                            isResult = false,
                            locale = locale,
                            onSelect = { picking = "from" },
                            onClear = { amount = "0" }
                        )
                        val display = converted?.let { CurrencyAmount.result(it, locale) }
                        CurrencyCard(
                            code = to,
                            title = stringResource(R.string.currency_receive_amount),
                            value = display?.let {
                                if (it.belowThreshold) "< ${it.text}" else it.text
                            } ?: "—",
                            isResult = true,
                            locale = locale,
                            onSelect = { picking = "to" },
                            swapAngle = swapAngle,
                            onSwap = ::swap
                        )
                        RateInfo(
                            snapshot = activeSnapshot,
                            status = status,
                            loading = loading,
                            now = now,
                            locale = locale,
                            unitRate = unitRate,
                            from = from,
                            to = to,
                            onRefresh = {
                                if (!loading) scope.launch { refresh(true) }
                            }
                        )
                    }
                }
                val keyAction: (String) -> Unit = { key -> amount = CurrencyAmount.press(amount, key) }
                if (wide) {
                    Row(
                        Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Box(Modifier.weight(1.1f).fillMaxHeight().verticalScroll(rememberScrollState())) { details() }
                        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                            if (maxHeight >= 208.dp) {
                                CurrencyKeypad(locale, keyAction, Modifier.fillMaxSize(), compact = maxHeight < 460.dp)
                            } else {
                                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                    CurrencyKeypad(locale, keyAction, Modifier.fillMaxWidth().height(208.dp), compact = true)
                                }
                            }
                        }
                    }
                } else if (availableHeight < 430.dp) {
                    // Compact multi-window: scroll the entire body rather than squeezing away
                    // the amount fields or shrinking keys below their touch targets.
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        details()
                        CurrencyKeypad(locale, keyAction, Modifier.fillMaxWidth().height(224.dp), compact = true)
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) { details() }
                    val keyHeight = (availableHeight * .38f).coerceIn(208.dp, 344.dp)
                    CurrencyKeypad(locale, keyAction, Modifier.fillMaxWidth().height(keyHeight), compact = keyHeight < 245.dp)
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun CurrencyCard(
    code: String,
    title: String,
    value: String,
    isResult: Boolean,
    locale: Locale,
    onSelect: () -> Unit,
    onClear: (() -> Unit)? = null,
    swapAngle: Float = 0f,
    onSwap: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val ink = if (isResult) colors.onPrimaryContainer else colors.onSurface
    val name = CurrencyCatalog.label(code, locale)
    val clearLabel = stringResource(R.string.currency_clear)
    val valueCue = rememberValueCue(value, enabled = isResult)
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = if (isResult) colors.primaryContainer else colors.surfaceContainer,
        contentColor = ink,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.labelMedium, color = ink)
                    TextButton(
                        onClick = onSelect,
                        contentPadding = PaddingValues(end = 6.dp),
                        modifier = Modifier.testTag(if (isResult) "currency-to" else "currency-from"),
                    ) {
                        Text(code, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = ink)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(18.dp), tint = ink)
                        Spacer(Modifier.width(6.dp))
                        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium, color = ink)
                    }
                }
                if (onSwap != null) {
                    FilledIconButton(
                        onClick = onSwap,
                        modifier = Modifier.testTag("currency-swap").size(52.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.primary, contentColor = colors.onPrimary)
                    ) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = stringResource(R.string.currency_swap), modifier = Modifier.rotate(swapAngle))
                    }
                }
                if (onClear != null) {
                    TextButton(
                        onClick = onClear,
                        modifier = Modifier.testTag("currency-clear").semantics {
                            contentDescription = clearLabel
                        },
                    ) { Text("AC", color = ink) }
                }
            }
            val scroll = rememberScrollState()
            Text(
                value,
                style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                // Stable baseline/typography: long exact decimals scroll rather than
                // jumping between two sizes as individual digits are entered.
                fontSize = 36.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                color = ink,
                modifier = Modifier.fillMaxWidth().horizontalScroll(scroll)
                    .testTag(if (isResult) "currency-result" else "currency-amount")
                    .graphicsLayer { alpha = (.86f + .14f * valueCue.value).coerceIn(.86f, 1f) },
            )
        }
    }
}

@Composable
private fun RateInfo(
    snapshot: RateSnapshot?,
    status: RateStatus?,
    loading: Boolean,
    now: Long,
    locale: Locale,
    unitRate: BigDecimal?,
    from: String,
    to: String,
    onRefresh: () -> Unit,
) {
    val dateFormat = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale) }
    val stale = snapshot?.let { now >= it.nextUpdateMillis } == true
    val statusRes = when {
        loading -> R.string.currency_checking
        snapshot == null -> R.string.currency_unavailable
        stale && status == RateStatus.CACHED_ERROR -> R.string.currency_stale_cached_error
        stale && status == RateStatus.THROTTLED -> R.string.currency_stale_throttled
        stale -> R.string.currency_stale
        status == RateStatus.CACHED_ERROR -> R.string.currency_cached_error
        status == RateStatus.THROTTLED -> R.string.currency_throttled
        status == RateStatus.UPDATED -> R.string.currency_updated
        else -> R.string.currency_saved
    }
    val statusColor = if (!loading && (snapshot == null || stale || status == RateStatus.CACHED_ERROR))
        MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 4.dp, bottom = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(statusRes), style = MaterialTheme.typography.labelMedium, color = statusColor,
                        modifier = Modifier.testTag("currency-rate-status"))
                    if (unitRate != null) {
                        val display = CurrencyAmount.result(unitRate, locale)
                        Text(
                            stringResource(R.string.currency_unit_rate, from, if (display.belowThreshold) "< ${display.text}" else display.text, to),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    } else if (!loading && snapshot != null) {
                        Text(stringResource(R.string.currency_pair_missing), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (loading) CircularProgressIndicator(Modifier.size(21.dp).testTag("currency-loading"), strokeWidth = 2.dp)
                IconButton(
                    onClick = onRefresh,
                    enabled = !loading,
                    modifier = Modifier.testTag("currency-refresh")
                ) { Icon(Icons.Default.Sync, contentDescription = stringResource(R.string.currency_refresh)) }
            }
            if (snapshot != null) {
                Text(stringResource(R.string.currency_quote_time, dateFormat.format(Date(snapshot.updatedAtMillis))),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("currency-rate-date"))
                Text(stringResource(R.string.currency_fetch_time, dateFormat.format(Date(snapshot.fetchedAtMillis))),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val uri = LocalUriHandler.current
            TextButton(
                onClick = {
                    try { uri.openUri("https://www.exchangerate-api.com") } catch (_: IllegalArgumentException) {}
                },
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.testTag("currency-attribution")
            ) {
                Text("Rates By Exchange Rate API", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun CurrencyKeypad(locale: Locale, onKey: (String) -> Unit, modifier: Modifier, compact: Boolean) {
    val decimal = DecimalFormatSymbols.getInstance(locale).decimalSeparator.toString()
    val rows = remember(decimal) {
        listOf(
            listOf("7", "8", "9"),
            listOf("4", "5", "6"),
            listOf("1", "2", "3"),
            listOf(decimal, "0", "⌫")
        )
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        rows.forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { label ->
                    val key = when (label) { decimal -> "."; "⌫" -> "back"; else -> label }
                    val desc = when (key) { "back" -> R.string.btn_backspace; "." -> R.string.btn_decimal; else -> null }
                    CalcButtonView(
                        button = CalcButton(label, if (key == "back") ButtonType.BACKSPACE else ButtonType.NUMBER, desc),
                        onClick = { onKey(key) },
                        compact = compact,
                        modifier = Modifier.weight(1f).fillMaxHeight().testTag(
                            if (key == ".") "currency-key-decimal" else "currency-key-$key"
                        )
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CurrencyPicker(
    selected: String,
    codes: Collection<String>,
    available: Collection<String>?,
    locale: Locale,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val results = remember(query, codes, locale) { CurrencyCatalog.search(query, codes.distinct(), locale) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val reduced = LocalCalcReducedMotion.current
    var closing by remember { mutableStateOf(false) }
    fun choose(code: String) {
        if (closing) return
        closing = true
        // Commit pair and BigDecimal result now; the physical sheet can finish
        // its exit spring independently. Guard repeated row clicks while closing.
        onSelect(code)
        if (reduced) onDismiss()
        else scope.launch {
            sheet.hide()
            onDismiss()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp).imePadding()) {
            Column(Modifier.fillMaxWidth().heightIn(max = minOf(maxHeight, 584.dp)).padding(bottom = 12.dp)) {
                Text(stringResource(R.string.currency_choose), style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(bottom = 10.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(80) },
                    modifier = Modifier.fillMaxWidth().testTag("currency-search"),
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    label = { Text(stringResource(R.string.currency_search)) },
                    shape = RoundedCornerShape(24.dp),
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                if (query.isBlank()) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CurrencyCatalog.majors.take(8).forEach { code ->
                            FilterChip(selected = code == selected, onClick = { choose(code) }, enabled = !closing, label = { Text(code) })
                        }
                    }
                }
                if (results.isEmpty()) {
                    Text(stringResource(R.string.currency_no_matches), style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp))
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(results, key = { it }) { code ->
                        val active = code == selected
                        Surface(
                            onClick = { choose(code) },
                            enabled = !closing,
                            shape = RoundedCornerShape(17.dp),
                            color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth().testTag("currency-option-$code"),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)
                                    .sizeIn(minHeight = 36.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(code, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(CurrencyCatalog.label(code, locale), style = MaterialTheme.typography.bodyMedium)
                                    if (available != null && code !in available) Text(
                                        stringResource(R.string.currency_pair_missing), style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                if (active) Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}
