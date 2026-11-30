package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.AccountingEntry
import com.example.ui.components.BengaliFormatters
import com.example.ui.components.MinimalTractorTopBar
import com.example.ui.components.PaymentStatusBadge
import com.example.ui.theme.AgriGreen
import com.example.ui.theme.AgriGreenLight
import com.example.ui.theme.CashGreen
import com.example.ui.theme.DriverRedAccent
import com.example.ui.theme.DueRedText
import com.example.ui.theme.LocalPortalColors
import com.example.ui.theme.PendingAmberText
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TextSecondaryDark
import com.example.ui.viewmodel.MainUiState
import kotlin.math.roundToLong

enum class AccountingSubSection(val label: String) {
    ACCOUNTING("জমির হিসাব")
}

private enum class AccountingStatusFilter(val label: String) {
    ALL("সব"),
    TODAY("আজকের"),
    PAID("পরিশোধ"),
    DUE("বাকি")
}

@Composable
fun AccountingAndFuelScreen(
    uiState: MainUiState,
    initialSubSection: AccountingSubSection = AccountingSubSection.ACCOUNTING,
    onOpenNewAccounting: () -> Unit,
    onSettleDue: (AccountingEntry, Double) -> Unit,
    onEditEntry: (AccountingEntry) -> Unit,
    onDeleteEntry: (AccountingEntry) -> Unit
) {
    val portalColors = LocalPortalColors.current
    var statusFilter by remember { mutableStateOf(AccountingStatusFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearchExpanded by remember { mutableStateOf(false) }
    var entryToSettle by remember { mutableStateOf<AccountingEntry?>(null) }
    var entryToDelete by remember { mutableStateOf<AccountingEntry?>(null) }
    val searchFocusRequester = remember { FocusRequester() }

    LaunchedEffect(isSearchExpanded) {
        if (isSearchExpanded) {
            try {
                searchFocusRequester.requestFocus()
            } catch (_: Exception) {
            }
        }
    }

    val filteredEntries = remember(
        uiState.accountingEntries,
        statusFilter,
        searchQuery,
        uiState.todayDate
    ) {
        uiState.accountingEntries.filter { entry ->
            val matchesFilter = when (statusFilter) {
                AccountingStatusFilter.ALL -> true
                AccountingStatusFilter.TODAY -> BengaliFormatters.isSameDate(entry.effectiveDate, uiState.todayDate)
                AccountingStatusFilter.PAID -> entry.paymentStatus == "পরিশোধ"
                AccountingStatusFilter.DUE -> entry.paymentStatus == "বাকি"
            }
            val matchesSearch = searchQuery.isBlank() ||
                entry.ownerName.contains(searchQuery, ignoreCase = true) ||
                entry.driverName.contains(searchQuery, ignoreCase = true) ||
                (entry.note ?: "").contains(searchQuery, ignoreCase = true)
            matchesFilter && matchesSearch
        }
    }

    val filteredKatha = remember(filteredEntries) { filteredEntries.sumOf { it.kathaEquivalent } }
    val filteredTotal = remember(filteredEntries) { filteredEntries.sumOf { it.totalAmount } }
    val filteredCash = remember(filteredEntries) { filteredEntries.sumOf { it.paidAmount } }
    val filteredDue = remember(filteredEntries) { filteredEntries.sumOf { it.dueAmount } }
    val actualTodayCash = remember(uiState.accountingEntries, uiState.todayDate) {
        uiState.accountingEntries
            .filter { BengaliFormatters.isSameDate(it.effectiveDate, uiState.todayDate) }
            .sumOf { it.paidAmount }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(portalColors.scaffoldBg)
    ) {
        MinimalTractorTopBar()

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .align(Alignment.CenterHorizontally),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top bar: Land Calculation tab + compact smaller-height Search button (Fuel option removed)
            item {
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, portalColors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1.35f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(portalColors.primaryActionBg)
                                .padding(vertical = 9.dp)
                                .testTag("subtab_accounting"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = initialSubSection.label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    color = portalColors.primaryActionText,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }

                        Surface(
                            onClick = {
                                if (isSearchExpanded && searchQuery.isBlank()) {
                                    isSearchExpanded = false
                                } else {
                                    isSearchExpanded = true
                                }
                            },
                            color = if (isSearchExpanded || searchQuery.isNotBlank()) {
                                AgriGreenLight
                            } else {
                                Color(0xFFF4F6F4)
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isSearchExpanded || searchQuery.isNotBlank()) AgriGreen else portalColors.cardBorder
                            ),
                            modifier = Modifier
                                .weight(0.85f)
                                .height(36.dp)
                                .testTag("accounting_search_button")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = "খুঁজুন",
                                    tint = if (isSearchExpanded || searchQuery.isNotBlank()) AgriGreen else TextPrimaryDark,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (searchQuery.isNotBlank()) "খুঁজছে" else "খুঁজুন",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        color = if (isSearchExpanded || searchQuery.isNotBlank()) AgriGreen else TextPrimaryDark,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Expandable compact search field triggered by the Search button
            item {
                AnimatedVisibility(visible = isSearchExpanded || searchQuery.isNotBlank()) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("গ্রাহকের নাম বা নোট দিয়ে খুঁজুন...") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    if (searchQuery.isNotEmpty()) {
                                        searchQuery = ""
                                    } else {
                                        isSearchExpanded = false
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "বন্ধ করুন")
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(searchFocusRequester)
                            .testTag("accounting_search_input")
                    )
                }
            }

            // Summary Bar (reflects current filter/today/search)
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, portalColors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (statusFilter == AccountingStatusFilter.TODAY) {
                                    "আজকের হিসাব (${uiState.todayDate})"
                                } else {
                                    "সর্বমোট সারসংক্ষেপ"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = TextSecondaryDark,
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                            Surface(color = AgriGreenLight, shape = RoundedCornerShape(50.dp)) {
                                Text(
                                    text = "আজকের নগদ: ${BengaliFormatters.formatTaka(actualTodayCash)}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = AgriGreen,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            SummaryMiniCol("মোট চাষ", BengaliFormatters.formatBighaKatha(filteredKatha), AgriGreen)
                            SummaryMiniCol("মোট টাকা", BengaliFormatters.formatTaka(filteredTotal), TextPrimaryDark)
                            SummaryMiniCol("নগদ", BengaliFormatters.formatTaka(filteredCash), CashGreen)
                            SummaryMiniCol("বাকি", BengaliFormatters.formatTaka(filteredDue), DueRedText)
                        }
                    }
                }
            }

            // Filter Chips + Quick Add (horizontally scrollable so chips never crowd)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AccountingStatusFilter.entries.forEach { f ->
                            FilterChip(
                                selected = statusFilter == f,
                                onClick = { statusFilter = f },
                                label = { Text(f.label) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    TextButton(onClick = onOpenNewAccounting) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("নতুন হিসাব", fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (filteredEntries.isEmpty()) {
                item {
                    EmptyListCard(
                        icon = Icons.Filled.Calculate,
                        message = "কোনো হিসাব পাওয়া যায়নি",
                        actionText = "নতুন হিসাব যোগ করুন",
                        onAction = onOpenNewAccounting
                    )
                }
            } else {
                items(filteredEntries, key = { it.id }) { entry ->
                    AccountingItemCard(
                        entry = entry,
                        onSettleClick = { entryToSettle = entry },
                        onEditClick = { onEditEntry(entry) },
                        onDeleteClick = { entryToDelete = entry }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    entryToSettle?.let { target ->
        SettleDueDialog(
            entry = target,
            onDismiss = { entryToSettle = null },
            onConfirm = { amount ->
                onSettleDue(target, amount)
                entryToSettle = null
            }
        )
    }

    entryToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { entryToDelete = null },
            title = { Text("হিসাব মুছবেন?", fontWeight = FontWeight.Bold) },
            text = {
                Text("${target.ownerName} (${BengaliFormatters.formatBighaKatha(target.kathaEquivalent)} • ${BengaliFormatters.formatTaka(target.totalAmount)}) হিসাবটি মুছে ফেলতে চান?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteEntry(target)
                        entryToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DriverRedAccent)
                ) {
                    Text("মুছে ফেলুন")
                }
            },
            dismissButton = {
                TextButton(onClick = { entryToDelete = null }) { Text("বাতিল") }
            }
        )
    }
}

@Composable
private fun SummaryMiniCol(label: String, value: String, valueColor: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark))
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(
                color = valueColor,
                fontWeight = FontWeight.Bold
            )
        )
    }
}

@Composable
private fun AccountingItemCard(
    entry: AccountingEntry,
    onSettleClick: () -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val portalColors = LocalPortalColors.current
    val timeLabel = BengaliFormatters.extractTimeLabel(entry.entryTime, entry.createdAt)
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, portalColors.cardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.ownerName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = buildString {
                            append(BengaliFormatters.formatBighaKatha(entry.kathaEquivalent))
                            append(" • ${entry.effectiveDate}")
                            if (timeLabel.isNotBlank()) append(" • $timeLabel")
                        },
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PaymentStatusBadge(status = entry.paymentStatus)
                    IconButton(onClick = onEditClick) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "হিসাব সম্পাদনা",
                            tint = AgriGreen,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(onClick = onDeleteClick) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "হিসাব মুছুন",
                            tint = DueRedText,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "মোট: ${BengaliFormatters.formatTaka(entry.totalAmount)}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                Text(
                    text = "নগদ: ${BengaliFormatters.formatTaka(entry.paidAmount)}",
                    style = MaterialTheme.typography.bodyMedium.copy(color = CashGreen, fontWeight = FontWeight.SemiBold)
                )
                Text(
                    text = "বাকি: ${BengaliFormatters.formatTaka(entry.dueAmount)}",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = if (entry.dueAmount > 0) DueRedText else TextSecondaryDark,
                        fontWeight = FontWeight.SemiBold
                    )
                )
            }

            if (!entry.note.isNullOrBlank()) {
                Text(
                    text = "নোট: ${entry.note}",
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }

            if (entry.dueAmount > 0) {
                OutlinedButton(
                    onClick = onSettleClick,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("বাকি টাকা জমা দিন", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun EmptyListCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    message: String,
    actionText: String,
    onAction: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, LocalPortalColors.current.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = TextSecondaryDark.copy(alpha = 0.5f),
                modifier = Modifier.size(46.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = message, style = MaterialTheme.typography.titleMedium, color = TextSecondaryDark)
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(onClick = onAction, shape = RoundedCornerShape(50.dp)) {
                Text(actionText)
            }
        }
    }
}

@Composable
private fun SettleDueDialog(
    entry: AccountingEntry,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit
) {
    var payAmount by remember { mutableStateOf(entry.dueAmount.roundToLong().toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("বাকি পরিশোধ (${entry.ownerName})", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("বর্তমান বাকি: ${BengaliFormatters.formatTaka(entry.dueAmount)}")
                OutlinedTextField(
                    value = payAmount,
                    onValueChange = { payAmount = it },
                    label = { Text("জমা টাকা (৳)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val value = payAmount.toDoubleOrNull() ?: 0.0
                    if (value > 0) onConfirm(value)
                }
            ) {
                Text("সংরক্ষণ করুন")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("বাতিল") }
        }
    )
}
