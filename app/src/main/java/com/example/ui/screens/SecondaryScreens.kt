package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.*
import com.example.localization.AppStrings
import com.example.ui.MainViewModel
import com.example.ui.UiState
import com.example.ui.components.WeAppButton
import com.example.ui.components.WeAppEmptyState
import com.example.ui.components.WeAppFullScreenOverlay
import com.example.ui.components.WeAppGradientButton
import com.example.ui.components.WeAppIconButton
import com.example.ui.components.WeAppOutlinedButton
import com.example.ui.components.WeAppTextButton
import com.example.ui.components.WeSecondaryTopBar
import com.example.ui.theme.*

@Composable
fun WalletScreen(
    currentUser: PrivateUser,
    transactionsState: UiState<List<WalletTransaction>>,
    withdrawalsState: UiState<List<WithdrawRecord>> = UiState.Success(emptyList()),
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onClaimDaily: () -> Unit,
    onWithdrawCoins: (
        amountCoins: Long,
        payoutMethod: String,
        destination: String,
        idempotencyKey: String,
        onDone: () -> Unit
    ) -> Unit = { _, _, _, _, onDone -> onDone() },
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    var showWithdrawDialog by remember { mutableStateOf(false) }
    val accountAgeHours = remember(currentUser.createdAt) {
        val created = currentUser.createdAt ?: System.currentTimeMillis()
        ((System.currentTimeMillis() - created).coerceAtLeast(0L)) / 3_600_000L
    }
    val isContactVerified = currentUser.emailVerified || currentUser.phoneVerified
    val canWithdraw = currentUser.coins >= 1000L && isContactVerified && accountAgeHours >= 24L
    val userCountry = remember(currentUser.countryCode) { GlobalCountries.byCode(currentUser.countryCode) }
    val balanceLocal = remember(currentUser.coins, userCountry) {
        GlobalFormatters.formatCoinsValue(currentUser.coins, userCountry)
    }
    val rate100Coins = remember(userCountry) {
        GlobalFormatters.formatCoinsValue(100L, userCountry)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        WeSecondaryTopBar(strings.walletTitle, onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WeBrandGradient, RoundedCornerShape(24.dp))
                        .padding(22.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "${strings.currentBalance} • ${userCountry.flag} ${userCountry.currencyCode}",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White.copy(0.85f)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.MonetizationOn, contentDescription = null, tint = WeGold, modifier = Modifier.size(34.dp))
                            Column {
                                Text(
                                    text = "${currentUser.coins} WeCoins",
                                    style = MaterialTheme.typography.headlineLarge,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "≈ $balanceLocal  (100 Coins = $rate100Coins)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = WeGold
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            WeAppButton(
                                onClick = onClaimDaily,
                                isLoading = MainViewModel.ACTION_CLAIM_DAILY in loadingActions,
                                spinnerColor = Color.Black,
                                modifier = Modifier.testTag("claim_daily_coins_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = WeGold, contentColor = Color.Black),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(strings.claimDailyBonus, fontWeight = FontWeight.Bold)
                            }
                            WeAppOutlinedButton(
                                onClick = { showWithdrawDialog = true },
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.7f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.testTag("open_withdraw_dialog_button")
                            ) {
                                Icon(Icons.Filled.AccountBalanceWallet, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Withdraw", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Withdrawal Security Rules", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            text = if (currentUser.coins >= 1000L) "✓ Balance >= 1,000 WeCoins" else "• Need at least 1,000 WeCoins (${currentUser.coins}/1000)",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (currentUser.coins >= 1000L) WeEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (isContactVerified) "✓ Account verified (Email / Phone)" else "• Verify your email or phone in Settings",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isContactVerified) WeEmerald else WeRose
                        )
                        Text(
                            text = if (accountAgeHours >= 24L) "✓ Account age >= 24 hours (${accountAgeHours}h)" else "• Account must be 24h+ old (${accountAgeHours}h/24h)",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (accountAgeHours >= 24L) WeEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            val withdrawals = (withdrawalsState as? UiState.Success)?.data ?: emptyList()
            if (withdrawals.isNotEmpty()) {
                item {
                    Text("Withdrawal History", style = MaterialTheme.typography.titleLarge)
                }
                items(withdrawals, key = { "w_${it.id}" }) { record ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "${record.payoutMethod.replace('_', ' ').uppercase()} • ${record.destinationMasked}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${record.status.uppercase()} • ${GlobalFormatters.formatRelativeTime(record.createdAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "-${record.amountCoins} Coins",
                                style = MaterialTheme.typography.titleMedium,
                                color = WeGold,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            item {
                Text(strings.transactionHistory, style = MaterialTheme.typography.titleLarge)
            }

            when (transactionsState) {
                is UiState.Loading -> item { CircularProgressIndicator(color = WePurple) }
                is UiState.Error -> item { Text(transactionsState.message, color = WeRose) }
                is UiState.Success -> {
                    val txs = transactionsState.data
                    if (txs.isEmpty()) {
                        item {
                            WeAppEmptyState(
                                icon = Icons.Filled.ReceiptLong,
                                title = strings.noTransactionsYet,
                                subtitle = strings.claimDailyBonus
                            )
                        }
                    } else {
                        items(txs, key = { it.id }) { tx ->
                            val dateStr = GlobalFormatters.formatRelativeTime(tx.createdAt)
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(tx.title, style = MaterialTheme.typography.titleMedium)
                                        Text(dateStr, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(
                                        text = if (tx.txType == "earn") "+${tx.amount}" else "-${tx.amount}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (tx.txType == "earn") WeEmerald else WeRose,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showWithdrawDialog) {
        var amountInput by remember { mutableStateOf("1000") }
        var payoutMethod by remember { mutableStateOf("bank_transfer") }
        var destinationInput by remember { mutableStateOf("") }
        var localError by remember { mutableStateOf<String?>(null) }
        val idempotencyKey = remember { java.util.UUID.randomUUID().toString() }
        val isWithdrawing = "withdraw_coins" in loadingActions

        WeAppFullScreenOverlay(
            title = "Withdraw WeCoins",
            subtitle = "Available: ${currentUser.coins} WeCoins",
            onDismiss = { if (!isWithdrawing) showWithdrawDialog = false },
            backTestTag = "withdraw_back_button",
            bottomBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WeAppOutlinedButton(
                        onClick = { if (!isWithdrawing) showWithdrawDialog = false },
                        enabled = !isWithdrawing,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("Cancel") }
                    WeAppButton(
                        onClick = {
                            val coins = amountInput.toLongOrNull() ?: 0L
                            if (coins < 1000L) {
                                localError = "Minimum withdrawal is 1,000 WeCoins."
                                return@WeAppButton
                            }
                            if (destinationInput.trim().length < 4) {
                                localError = "Enter valid payout account details."
                                return@WeAppButton
                            }
                            onWithdrawCoins(coins, payoutMethod, destinationInput.trim(), idempotencyKey) {
                                showWithdrawDialog = false
                            }
                        },
                        enabled = !isWithdrawing,
                        isLoading = isWithdrawing,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("submit_withdraw_button")
                    ) {
                        Text("Submit Request")
                    }
                }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (!canWithdraw) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = WeRose.copy(alpha = 0.1f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Note: Server requires >= 1,000 WeCoins, verified email or phone, and 24h+ account age.",
                            style = MaterialTheme.typography.bodySmall,
                            color = WeRose,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { raw ->
                        amountInput = raw.filter { it.isDigit() }.take(7)
                        localError = null
                    },
                    label = { Text("Amount (min 1000 WeCoins)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("withdraw_amount_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(
                        selected = payoutMethod == "bank_transfer",
                        onClick = { payoutMethod = "bank_transfer" },
                        label = { Text("Bank Transfer") }
                    )
                    FilterChip(
                        selected = payoutMethod == "mobile_money",
                        onClick = { payoutMethod = "mobile_money" },
                        label = { Text("Mobile Money") }
                    )
                }
                OutlinedTextField(
                    value = destinationInput,
                    onValueChange = {
                        destinationInput = it.take(120)
                        localError = null
                    },
                    label = { Text(if (payoutMethod == "mobile_money") "Mobile Money Number" else "Bank Name & Account Number") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("withdraw_destination_input")
                )
                if (localError != null) {
                    Text(localError ?: "", style = MaterialTheme.typography.bodySmall, color = WeRose)
                }
            }
        }
    }
}

@Composable
fun MarketplaceScreen(
    currentUser: PrivateUser,
    listingsState: UiState<List<MarketplaceListing>>,
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onCreateListing: (title: String, desc: String, category: String, priceNgn: Long) -> Unit,
    onMarkSold: (String) -> Unit,
    onMessageSeller: (sellerId: String, sellerName: String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    var showSellDialog by remember { mutableStateOf(false) }
    val userCountry = remember(currentUser.countryCode) { GlobalCountries.byCode(currentUser.countryCode) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        WeSecondaryTopBar("${strings.marketplaceTitle} (${userCountry.currencyCode})", onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                WeAppGradientButton(
                    text = strings.sellItem,
                    icon = Icons.Filled.AddBusiness,
                    isLoading = MainViewModel.ACTION_CREATE_LISTING in loadingActions,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "marketplace_sell_button",
                    onClick = { showSellDialog = true }
                )
            }

            when (listingsState) {
                is UiState.Loading -> item { CircularProgressIndicator(color = WePurple) }
                is UiState.Error -> item { Text(listingsState.message, color = WeRose) }
                is UiState.Success -> {
                    val items = listingsState.data
                    if (items.isEmpty()) {
                        item {
                            WeAppEmptyState(
                                icon = Icons.Filled.Storefront,
                                title = strings.noListingsYet,
                                subtitle = "Global Community Marketplace • ${userCountry.currencyCode}"
                            )
                        }
                    } else {
                        items(items, key = { it.id }) { item ->
                            val localPrice = GlobalFormatters.formatNgnInLocalCurrency(item.priceNgn, userCountry)
                            Card(
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                        ) {
                                            Text(
                                                text = item.category,
                                                style = MaterialTheme.typography.labelMedium,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                        Text(
                                            text = localPrice,
                                            style = MaterialTheme.typography.titleLarge,
                                            color = WeGold,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text(item.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        text = "${item.sellerName} • ${item.sellerCountryFlag} ${item.sellerCity} • ${GlobalFormatters.formatRelativeTime(item.createdAt)} • ${item.status.uppercase()}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (item.status == "sold") WeRose else WeEmerald
                                    )
                                    if (item.sellerId == currentUser.userId && item.status == "available") {
                                        WeAppOutlinedButton(
                                            onClick = { onMarkSold(item.id) },
                                            isLoading = "mark_sold_${item.id}" in loadingActions
                                        ) {
                                            Text(strings.markSold)
                                        }
                                    } else if (item.sellerId != currentUser.userId && item.status == "available") {
                                        WeAppGradientButton(
                                            text = strings.messageSeller,
                                            isLoading = "start_chat_${item.sellerId}" in loadingActions,
                                            onClick = { onMessageSeller(item.sellerId, item.sellerName) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSellDialog) {
        var title by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("Electronics") }
        var localPriceInput by remember { mutableStateOf("") }

        WeAppFullScreenOverlay(
            title = strings.sellItem,
            subtitle = "Marketplace • ${userCountry.currencyCode}",
            onDismiss = { showSellDialog = false },
            backTestTag = "sell_item_back_button",
            bottomBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WeAppOutlinedButton(
                        onClick = { showSellDialog = false },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("Cancel") }
                    WeAppButton(
                        onClick = {
                            val entered = localPriceInput.toLongOrNull() ?: 0L
                            val normalizedNgn = if (userCountry.code == "NG" || userCountry.ngnConversionRate <= 0.0) entered
                            else (entered / userCountry.ngnConversionRate).toLong().coerceIn(0L, 100_000_000L)
                            if (title.isNotBlank() && desc.isNotBlank()) {
                                onCreateListing(title, desc, category, normalizedNgn)
                                showSellDialog = false
                            }
                        },
                        enabled = title.isNotBlank() && desc.isNotBlank(),
                        isLoading = MainViewModel.ACTION_CREATE_LISTING in loadingActions,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text(strings.postBtn) }
                }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(100) },
                    label = { Text("Item Title") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it.take(500) },
                    label = { Text("Description") },
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = localPriceInput,
                    onValueChange = { localPriceInput = it.filter { c -> c.isDigit() }.take(8) },
                    label = { Text("Price (${userCountry.currencySymbol} ${userCountry.currencyCode})") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Category", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Electronics", "Gaming", "Fashion").forEach { cat ->
                        FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat) })
                    }
                }
            }
        }
    }
}

@Composable
fun LiveScreen(
    currentUser: PrivateUser,
    roomsState: UiState<List<LiveRoom>>,
    activeRoomId: String?,
    liveMessages: List<LiveMessage>,
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onCreateAndJoinRoom: (title: String, topic: String) -> Unit,
    onJoinRoom: (String?) -> Unit,
    onSendLiveMessage: (roomId: String, text: String) -> Unit,
    onEndRoom: (String) -> Unit,
    onBack: () -> Unit
) {
    val rooms = (roomsState as? UiState.Success)?.data ?: emptyList()
    val activeRoom = rooms.firstOrNull { it.id == activeRoomId }

    if (activeRoomId != null && activeRoom != null) {
        BackHandler { onJoinRoom(null) }
        var draft by remember { mutableStateOf("") }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .navigationBarsPadding()
        ) {
            WeSecondaryTopBar("${activeRoom.title} • 🔴 ${activeRoom.viewerCount}", onBack = { onJoinRoom(null) })

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Host: ${activeRoom.hostName}", style = MaterialTheme.typography.titleMedium)
                            Text("Topic: ${activeRoom.topic}", style = MaterialTheme.typography.labelSmall, color = WePurple)
                        }
                        if (activeRoom.hostId == currentUser.userId && activeRoom.status == "live") {
                            WeAppButton(
                                onClick = { onEndRoom(activeRoom.id) },
                                isLoading = "end_live_${activeRoom.id}" in loadingActions,
                                colors = ButtonDefaults.buttonColors(containerColor = WeRose)
                            ) {
                                Text(strings.endLive, color = Color.White)
                            }
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(liveMessages, key = { it.id }) { msg ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = "${msg.senderName}: ${msg.text}",
                                modifier = Modifier.padding(10.dp),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(300) },
                        placeholder = { Text(strings.typeMessage) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp)
                    )
                    WeAppIconButton(
                        onClick = {
                            if (draft.isNotBlank()) {
                                onSendLiveMessage(activeRoom.id, draft)
                                draft = ""
                            }
                        },
                        enabled = draft.isNotBlank(),
                        isLoading = MainViewModel.ACTION_SEND_LIVE in loadingActions
                    ) {
                        Icon(Icons.Filled.Send, contentDescription = strings.send, tint = WePurple)
                    }
                }
            }
        }
        return
    }

    BackHandler(onBack = onBack)
    var showGoLiveDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        WeSecondaryTopBar(strings.liveTitle, onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                WeAppGradientButton(
                    text = strings.goLive,
                    icon = Icons.Filled.Podcasts,
                    isLoading = MainViewModel.ACTION_CREATE_LIVE in loadingActions,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "go_live_button",
                    onClick = { showGoLiveDialog = true }
                )
            }

            when (roomsState) {
                is UiState.Loading -> item { CircularProgressIndicator(color = WePurple) }
                is UiState.Error -> item { Text(roomsState.message, color = WeRose) }
                is UiState.Success -> {
                    val activeRooms = rooms.filter { it.status == "live" }
                    if (activeRooms.isEmpty()) {
                        item {
                            WeAppEmptyState(
                                icon = Icons.Filled.LiveTv,
                                title = strings.noLiveRoomsYet,
                                subtitle = strings.goLive
                            )
                        }
                    } else {
                        items(activeRooms, key = { it.id }) { room ->
                            Card(
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("🔴 LIVE • ${room.viewerCount} watching", style = MaterialTheme.typography.labelSmall, color = WeRose)
                                        Text(room.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text("${room.hostName} • ${room.topic}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    WeAppGradientButton(
                                        text = strings.joinRoom,
                                        onClick = { onJoinRoom(room.id) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showGoLiveDialog) {
        var title by remember { mutableStateOf("") }
        var topic by remember { mutableStateOf("Hangout") }
        WeAppFullScreenOverlay(
            title = strings.goLive,
            subtitle = "Start a live hangout room",
            onDismiss = { showGoLiveDialog = false },
            backTestTag = "go_live_back_button",
            bottomBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WeAppOutlinedButton(
                        onClick = { showGoLiveDialog = false },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("Cancel") }
                    WeAppGradientButton(
                        text = strings.goLive,
                        enabled = title.isNotBlank(),
                        isLoading = MainViewModel.ACTION_CREATE_LIVE in loadingActions,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        onClick = {
                            if (title.isNotBlank()) {
                                onCreateAndJoinRoom(title, topic)
                                showGoLiveDialog = false
                            }
                        }
                    )
                }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(100) },
                    label = { Text("Room Title") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = topic,
                    onValueChange = { topic = it.take(50) },
                    label = { Text("Topic") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun SubscriptionScreen(
    currentPlanCode: String,
    countryCode: String,
    strings: AppStrings,
    loadingActions: Set<String> = emptySet(),
    onSelectFreePlan: () -> Unit,
    onStartPaystackCheckout: (SubscriptionPlan) -> Unit,
    onCheckPendingPayment: () -> Unit = {},
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onCheckPendingPayment()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val userCountry = remember(countryCode) { GlobalCountries.byCode(countryCode) }
    val perks = mapOf(
        SubscriptionPlan.FREE to listOf("Social feed, Reels & Chat", "Gaming Arena access", "Earn WeCoins daily"),
        SubscriptionPlan.PRO to listOf("PRO Creator Badge", "+300 Bonus WeCoins", "Ad-Free experience & Priority Marketplace"),
        SubscriptionPlan.VIP to listOf("VIP Gold Crown Badge", "+1,000 Bonus WeCoins", "Ad-Free + Zero-fee Marketplace & Tournaments")
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        WeSecondaryTopBar("${strings.subscriptionTitle} (${userCountry.currencyCode})", onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!currentPlanCode.equals("FREE", ignoreCase = true)) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = WePurple.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, WePurple)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Filled.Verified, contentDescription = "PRO Active", tint = WePurple)
                            Column {
                                Text(
                                    text = "PRO Active (${currentPlanCode.uppercase()})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = WePurple,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Your creator perks and bonus WeCoins are unlocked.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            items(SubscriptionPlan.entries) { plan ->
                val isActive = currentPlanCode.equals(plan.code, ignoreCase = true)
                val accent = when (plan) {
                    SubscriptionPlan.VIP -> WeGold
                    SubscriptionPlan.PRO -> WePurple
                    SubscriptionPlan.FREE -> WePurple
                }
                val localPrice = GlobalFormatters.formatNgnInLocalCurrency(plan.priceNgn, userCountry)
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(if (isActive) 2.dp else 1.dp, if (isActive) accent else MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(plan.code, style = MaterialTheme.typography.headlineMedium, color = accent, fontWeight = FontWeight.Bold)
                            Text(
                                text = localPrice,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        perks[plan]?.forEach { perk ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                                Text(perk, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (isActive) {
                            OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) {
                                Text(if (plan == SubscriptionPlan.FREE) strings.activeLabel else "PRO Active")
                            }
                        } else {
                            val isBusy = "upgrade_${plan.code}" in loadingActions || "paystack_init_${plan.code}" in loadingActions
                            WeAppGradientButton(
                                text = if (plan == SubscriptionPlan.FREE) "Switch to FREE" else "Select Plan",
                                isLoading = isBusy,
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "select_plan_${plan.code}",
                                onClick = {
                                    if (plan == SubscriptionPlan.FREE) {
                                        onSelectFreePlan()
                                    } else {
                                        onStartPaystackCheckout(plan)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
