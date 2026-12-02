package com.billpro.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.billpro.app.data.*
import com.billpro.app.printing.InvoicePdfGenerator
import com.billpro.app.ui.components.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoicesScreen(
    dao: BillProDao,
    businessId: String = "default_biz",
    initialOpenCreate: Boolean = false,
    onCreatingBillChange: (Boolean) -> Unit = {},
    onBackClick: (() -> Unit)? = null,
    onStoreProfileClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var searchQuery by remember { mutableStateOf("") }
    var selectedStatus by remember { mutableStateOf("ALL") } // ALL, PAID, PARTIAL, UNPAID, CANCELLED

    var isCreateDialogOpen by remember { mutableStateOf(false) }
    var invoiceToEdit by remember { mutableStateOf<InvoiceEntity?>(null) }
    LaunchedEffect(initialOpenCreate) {
        if (initialOpenCreate) {
            isCreateDialogOpen = true
        }
    }
    LaunchedEffect(isCreateDialogOpen, invoiceToEdit) {
        onCreatingBillChange(isCreateDialogOpen || invoiceToEdit != null)
    }
    var selectedInvoiceForDetail by remember { mutableStateOf<InvoiceEntity?>(null) }
    var invoiceToCancel by remember { mutableStateOf<InvoiceEntity?>(null) }
    var invoiceForPayment by remember { mutableStateOf<InvoiceEntity?>(null) }
    var invoiceForPrintPreview by remember { mutableStateOf<InvoiceEntity?>(null) }
    var printLines by remember { mutableStateOf<List<InvoiceLineEntity>>(emptyList()) }
    var storeProfileState by remember { mutableStateOf<StoreProfile?>(null) }

    val allInvoices by if (searchQuery.isBlank()) {
        dao.observeInvoices(businessId).collectAsState(initial = emptyList())
    } else {
        dao.searchInvoices(businessId, searchQuery.trim()).collectAsState(initial = emptyList())
    }

    val filteredInvoices = remember(allInvoices, selectedStatus) {
        if (selectedStatus == "ALL") allInvoices else allInvoices.filter { it.status == selectedStatus }
    }

    val customers by dao.observeCustomers(businessId).collectAsState(initial = emptyList())
    val customerMap = remember(customers) { customers.associateBy { it.id } }

    if (isCreateDialogOpen || invoiceToEdit != null) {
        val wasEditing = invoiceToEdit != null
        BackHandler {
            isCreateDialogOpen = false
            invoiceToEdit = null
        }
        CreateInvoiceView(
            dao = dao,
            businessId = businessId,
            customers = customers,
            editingInvoice = invoiceToEdit,
            onDismiss = {
                isCreateDialogOpen = false
                invoiceToEdit = null
            },
            onInvoiceCreated = { invoiceId ->
                isCreateDialogOpen = false
                invoiceToEdit = null
                coroutineScope.launch {
                    val created = dao.getInvoiceById(invoiceId, businessId)
                    selectedInvoiceForDetail = created
                    snackbarHostState.showSnackbar(
                        if (wasEditing) "Invoice updated successfully" else "Invoice generated successfully"
                    )
                }
            }
        )
    } else {
        Scaffold(
            modifier = modifier,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = BillProTheme.colors.secondaryBackground
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .background(BillProTheme.colors.secondaryBackground)
            ) {
                BillProTopBar(
                    title = "Invoices & Billing",
                    onBackClick = onBackClick,
                    onStoreProfileClick = onStoreProfileClick
                )

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 100.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                // Header with Search and New Bill Action
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            SearchBar(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                                placeholder = "Search customer, phone, invoice #..."
                            )
                        }

                        Button(
                            onClick = { isCreateDialogOpen = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BillProTheme.colors.primaryYellow,
                                contentColor = BillProTheme.colors.primaryText
                            ),
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 13.dp)
                        ) {
                            Icon(Icons.Default.AddShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("New Bill", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }


            // Filter Chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ALL", "PAID", "PARTIAL", "UNPAID", "CANCELLED").forEach { status ->
                        val count = if (status == "ALL") allInvoices.size else allInvoices.count { it.status == status }
                        item {
                            FilterChip(
                                selected = selectedStatus == status,
                                onClick = { selectedStatus = status },
                                label = { Text("$status ($count)") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = BillProTheme.colors.accent,
                                    selectedLabelColor = Color(0xFF17130A),
                                    containerColor = BillProTheme.colors.surface,
                                    labelColor = BillProTheme.colors.textSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selectedStatus == status,
                                    borderColor = BillProTheme.colors.cardBorder,
                                    selectedBorderColor = BillProTheme.colors.accent
                                )
                            )
                        }
                    }
                }
            }

            // Invoices List
            if (filteredInvoices.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = BillProTheme.colors.cardBackground,
                        border = androidx.compose.foundation.BorderStroke(1.dp, BillProTheme.colors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Default.ReceiptLong,
                                contentDescription = null,
                                tint = BillProTheme.colors.muted,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = if (searchQuery.isNotEmpty()) "No matching invoices found" else "No invoices recorded",
                                color = BillProTheme.colors.text,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Click 'New Bill' to create your first invoice.",
                                color = BillProTheme.colors.muted,
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = { isCreateDialogOpen = true },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BillProTheme.colors.accent,
                                    contentColor = Color(0xFF17130A)
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.AddShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("+ Create First Bill", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            } else {
                items(filteredInvoices, key = { it.id }) { invoice ->
                    val customer = invoice.customerId?.let { customerMap[it] }
                    InvoiceCard(
                        invoice = invoice,
                        customerName = customer?.name ?: "Walk-in Customer",
                        onClick = { selectedInvoiceForDetail = invoice },
                        onCopyBillText = {
                            coroutineScope.launch {
                                val lines = dao.getInvoiceLines(invoice.id, businessId)
                                val store = StoreProfile.load(context, businessId)
                                copyBillToClipboard(context, invoice, lines, customer, store)
                            }
                        },
                        onPrintReceipt = {
                            coroutineScope.launch {
                                printLines = dao.getInvoiceLines(invoice.id, businessId)
                                storeProfileState = StoreProfile.load(context, businessId)
                                invoiceForPrintPreview = invoice
                            }
                        },
                        onSharePdf = {
                            coroutineScope.launch {
                                val lines = dao.getInvoiceLines(invoice.id, businessId)
                                val store = StoreProfile.load(context, businessId)
                                val pdf = InvoicePdfGenerator.generateInvoicePdf(context, invoice, lines, customer, store)
                                InvoicePdfGenerator.shareInvoicePdf(context, pdf)
                            }
                        },
                        onDownloadPdf = {
                            coroutineScope.launch {
                                val lines = dao.getInvoiceLines(invoice.id, businessId)
                                val store = StoreProfile.load(context, businessId)
                                val pdf = InvoicePdfGenerator.generateInvoicePdf(context, invoice, lines, customer, store)
                                val savedFile = InvoicePdfGenerator.savePdfToDownloads(context, pdf)
                                if (savedFile != null) {
                                    Toast.makeText(context, "Invoice saved to Downloads/BillPro/${savedFile.name}", Toast.LENGTH_LONG).show()
                                } else {
                                    Toast.makeText(context, "Failed to save PDF to Downloads", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}
}

    // Invoice Detail Dialog
    if (selectedInvoiceForDetail != null) {
        val invoice = selectedInvoiceForDetail!!
        val customer = invoice.customerId?.let { customerMap[it] }

        InvoiceDetailDialog(
            dao = dao,
            businessId = businessId,
            invoice = invoice,
            customer = customer,
            onDismiss = { selectedInvoiceForDetail = null },
            onPrintReceipt = { inv ->
                selectedInvoiceForDetail = null
                coroutineScope.launch {
                    printLines = dao.getInvoiceLines(inv.id, businessId)
                    storeProfileState = StoreProfile.load(context, businessId)
                    invoiceForPrintPreview = inv
                }
            },
            onRecordPayment = {
                invoiceForPayment = invoice
                selectedInvoiceForDetail = null
            },
            onEditInvoice = { inv ->
                selectedInvoiceForDetail = null
                invoiceToEdit = inv
            },
            onCancelInvoice = {
                invoiceToCancel = invoice
                selectedInvoiceForDetail = null
            }
        )
    }

    // In-App 80mm Print Receipt Dialog
    if (invoiceForPrintPreview != null && storeProfileState != null) {
        val invoice = invoiceForPrintPreview!!
        val customer = invoice.customerId?.let { customerMap[it] }
        PrintReceiptDialog(
            invoice = invoice,
            lines = printLines,
            customer = customer,
            store = storeProfileState!!,
            onDismiss = {
                invoiceForPrintPreview = null
            },
            onPrintSuccess = {
                invoiceForPrintPreview = null
            }
        )
    }

    // Record Payment Dialog
    if (invoiceForPayment != null) {
        RecordPaymentDialog(
            invoice = invoiceForPayment!!,
            onDismiss = { invoiceForPayment = null },
            onConfirmPayment = { amountPaise, paymentMode ->
                coroutineScope.launch {
                    dao.recordPaymentForBusiness(invoiceForPayment!!.id, businessId, amountPaise, paymentMode)
                    val updated = dao.getInvoiceById(invoiceForPayment!!.id, businessId)
                    selectedInvoiceForDetail = updated
                    invoiceForPayment = null
                    snackbarHostState.showSnackbar("Payment recorded successfully")
                }
            }
        )
    }

    // Cancel Invoice Confirmation Dialog
    if (invoiceToCancel != null) {
        AlertDialog(
            onDismissRequest = { invoiceToCancel = null },
            title = { Text("Cancel Invoice", color = BillProTheme.colors.text) },
            text = {
                Text(
                    "Are you sure you want to cancel invoice \"${invoiceToCancel!!.invoiceNumber}\"? Sold items will be automatically restored to your inventory stock.",
                    color = BillProTheme.colors.textSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toCancel = invoiceToCancel!!
                        coroutineScope.launch {
                            dao.cancelInvoiceWithStockRestorationForBusiness(toCancel.id, businessId)
                            invoiceToCancel = null
                            snackbarHostState.showSnackbar("Invoice cancelled & stock restored")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BillProTheme.colors.error)
                ) {
                    Text("Cancel Invoice", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { invoiceToCancel = null }) {
                    Text("Dismiss", color = BillProTheme.colors.muted)
                }
            },
            containerColor = BillProTheme.colors.surface,
            shape = RoundedCornerShape(16.dp)
        )
    }
}

@Composable
private fun InvoiceCard(
    invoice: InvoiceEntity,
    customerName: String,
    onClick: () -> Unit,
    onCopyBillText: () -> Unit,
    onPrintReceipt: () -> Unit,
    onSharePdf: () -> Unit,
    onDownloadPdf: () -> Unit
) {
    val dateText = remember(invoice.createdAtEpochMs) {
        val sdf = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
        sdf.format(Date(invoice.createdAtEpochMs))
    }

    val isPaid = invoice.status == "PAID"
    val isPartial = invoice.status == "PARTIAL"
    val isCancelled = invoice.status == "CANCELLED"

    val statusBadgeColor = when {
        isCancelled -> BillProTheme.colors.muted
        isPaid -> BillProTheme.colors.success
        isPartial -> BillProTheme.colors.warning
        else -> BillProTheme.colors.error
    }
    val statusContainerColor = when {
        isCancelled -> BillProTheme.colors.surfaceVariant
        isPaid -> BillProTheme.colors.successContainer
        isPartial -> BillProTheme.colors.warningContainer
        else -> BillProTheme.colors.errorContainer
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = BillProTheme.colors.cardBackground,
        border = androidx.compose.foundation.BorderStroke(1.dp, BillProTheme.colors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = invoice.invoiceNumber,
                        color = BillProTheme.colors.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(color = statusContainerColor, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = invoice.status,
                            color = statusBadgeColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Text(
                    text = dateText,
                    color = BillProTheme.colors.muted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }

            HorizontalDivider(color = BillProTheme.colors.cardBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = customerName,
                        color = BillProTheme.colors.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val balance = (invoice.totalPaise - invoice.paidPaise).coerceAtLeast(0)
                    if (balance > 0 && !isCancelled) {
                        Text(
                            text = "Due: ₹" + String.format(Locale.ENGLISH, "%,.2f", balance / 100.0),
                            color = BillProTheme.colors.warning,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "₹" + String.format(Locale.ENGLISH, "%,.2f", invoice.totalPaise / 100.0),
                        color = BillProTheme.colors.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )

                    // Copy bill text for WhatsApp button
                    IconButton(
                        onClick = onCopyBillText,
                        modifier = Modifier
                            .size(32.dp)
                            .background(BillProTheme.colors.surfaceVariant, CircleShape)
                    ) {
                        Icon(
                            Icons.Default.ContentCopy,
                            contentDescription = "Copy Bill",
                            tint = Color(0xFF2E7D32),
                            modifier = Modifier.size(15.dp)
                        )
                    }

                    // Print button
                    IconButton(
                        onClick = onPrintReceipt,
                        modifier = Modifier
                            .size(32.dp)
                            .background(BillProTheme.colors.accent, CircleShape)
                    ) {
                        Icon(
                            Icons.Default.Print,
                            contentDescription = "Print",
                            tint = Color(0xFF191919),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    // Download button
                    IconButton(
                        onClick = onDownloadPdf,
                        modifier = Modifier
                            .size(32.dp)
                            .background(BillProTheme.colors.surfaceVariant, CircleShape)
                    ) {
                        Icon(
                            Icons.Default.Download,
                            contentDescription = "Download PDF",
                            tint = BillProTheme.colors.text,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    // Share button
                    IconButton(
                        onClick = onSharePdf,
                        modifier = Modifier
                            .size(32.dp)
                            .background(BillProTheme.colors.surfaceVariant, CircleShape)
                    ) {
                        Icon(
                            Icons.Default.Share,
                            contentDescription = "Share PDF",
                            tint = BillProTheme.colors.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------------------
// CREATE INVOICE DIALOG (NO GST, PREVIOUS BALANCE OPTION, LIVE STOCK DECREMENT)
// -----------------------------------------------------------------------------------------
private data class DraftLineItem(
    val product: ProductEntity?,
    val description: String,
    val quantity: Double,
    val unitPricePaise: Long,
    val unit: String = product?.unit?.ifBlank { "pcs" } ?: "pcs",
    val quantityText: String = if (quantity % 1.0 == 0.0) quantity.toInt().toString() else "%.2f".format(Locale.ENGLISH, quantity),
    val rateText: String = String.format(Locale.ENGLISH, "%.2f", unitPricePaise / 100.0)
) {
    val lineTotalPaise: Long
        get() = (quantity * unitPricePaise).toLong()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateInvoiceView(
    dao: BillProDao,
    businessId: String = "default_biz",
    customers: List<CustomerEntity>,
    editingInvoice: InvoiceEntity? = null,
    onDismiss: () -> Unit,
    onInvoiceCreated: (Long) -> Unit
) {
    val isEditing = editingInvoice != null
    val coroutineScope = rememberCoroutineScope()
    val availableProducts by dao.observeProducts(businessId).collectAsState(initial = emptyList())

    var billDateOption by remember(editingInvoice?.id) {
        mutableStateOf(if (editingInvoice != null) "ORIGINAL" else "TODAY")
    }

    val autoInvoiceNo = remember(billDateOption, editingInvoice?.id) {
        if (editingInvoice != null) {
            editingInvoice.invoiceNumber
        } else {
            val cal = Calendar.getInstance()
            if (billDateOption == "YESTERDAY") {
                cal.add(Calendar.DAY_OF_YEAR, -1)
            }
            val sdf = SimpleDateFormat("yyyyMMdd-HHmm", Locale.getDefault())
            "INV-${sdf.format(cal.time)}"
        }
    }

    var invoiceNumber by remember(editingInvoice?.id) {
        mutableStateOf(editingInvoice?.invoiceNumber ?: autoInvoiceNo)
    }
    LaunchedEffect(autoInvoiceNo) {
        if (editingInvoice == null) {
            invoiceNumber = autoInvoiceNo
        }
    }
    var selectedCustomerId by remember(editingInvoice?.id) { mutableStateOf(editingInvoice?.customerId) }
    var hasUserChangedCustomerInEdit by remember(editingInvoice?.id) { mutableStateOf(false) }
    var customerSearchQuery by remember { mutableStateOf("") }
    var productSearchQuery by remember { mutableStateOf("") }
    var isBrowseCatalogOpen by remember { mutableStateOf(false) }

    var discountText by remember(editingInvoice?.id) {
        val initialDiscount = editingInvoice?.discountPaise ?: 0L
        mutableStateOf(
            if (initialDiscount > 0L) {
                if (initialDiscount % 100 == 0L) (initialDiscount / 100).toString()
                else String.format(Locale.ENGLISH, "%.2f", initialDiscount / 100.0)
            } else "0"
        )
    }
    var paymentMode by remember { mutableStateOf("Cash") }
    var notes by remember(editingInvoice?.id) { mutableStateOf(editingInvoice?.notes ?: "") }

    // Previous Balance states: auto-calculated from customer account + manual user entry/override
    var includePreviousBalance by remember(editingInvoice?.id) {
        mutableStateOf((editingInvoice?.previousBalancePaise ?: 0L) > 0L)
    }
    var customerPastBalancePaise by remember { mutableStateOf(0L) }
    var manualPreviousBalanceText by remember(editingInvoice?.id) {
        val initialPrev = editingInvoice?.previousBalancePaise ?: 0L
        mutableStateOf(
            if (initialPrev > 0L) {
                if (initialPrev % 100 == 0L) (initialPrev / 100).toString()
                else String.format(Locale.ENGLISH, "%.2f", initialPrev / 100.0)
            } else "0"
        )
    }
    var isManualBalanceOverridden by remember(editingInvoice?.id) { mutableStateOf(false) }

    val selectedCustomer = remember(selectedCustomerId, customers) {
        selectedCustomerId?.let { id -> customers.firstOrNull { it.id == id } }
    }

    LaunchedEffect(selectedCustomerId) {
        val cid = selectedCustomerId
        if (cid != null) {
            val unpaid = dao.getCustomerUnpaidInvoiceBalance(cid, businessId, editingInvoice?.id ?: 0L)
            val cust = customers.firstOrNull { it.id == cid }
            val opening = cust?.openingBalancePaise ?: 0L
            val pastDue = (opening + unpaid).coerceAtLeast(0L)
            customerPastBalancePaise = pastDue
            if (!isEditing || hasUserChangedCustomerInEdit) {
                includePreviousBalance = pastDue > 0
                manualPreviousBalanceText = if (pastDue > 0) {
                    if (pastDue % 100 == 0L) (pastDue / 100).toString()
                    else String.format(Locale.ENGLISH, "%.2f", pastDue / 100.0)
                } else "0"
                isManualBalanceOverridden = false
            }
        } else {
            customerPastBalancePaise = 0L
            if (!isEditing || hasUserChangedCustomerInEdit) {
                includePreviousBalance = false
                manualPreviousBalanceText = "0"
                isManualBalanceOverridden = false
            }
        }
    }

    val lineItems = remember(editingInvoice?.id) { mutableStateListOf<DraftLineItem>() }
    var isEditLinesLoaded by remember(editingInvoice?.id) { mutableStateOf(editingInvoice == null) }
    LaunchedEffect(editingInvoice?.id, availableProducts) {
        if (editingInvoice != null && !isEditLinesLoaded) {
            val existingLines = dao.getInvoiceLines(editingInvoice.id, businessId)
            lineItems.clear()
            existingLines.forEach { line ->
                val matchedProd = line.productId?.let { pid -> availableProducts.firstOrNull { it.id == pid } }
                lineItems.add(
                    DraftLineItem(
                        product = matchedProd,
                        description = line.description,
                        quantity = line.quantity,
                        unitPricePaise = line.unitPricePaise,
                        unit = line.unit.ifBlank { "pcs" }
                    )
                )
            }
            isEditLinesLoaded = true
        }
    }

    // Filter customers based on search query
    val filteredCustomers = remember(customers, customerSearchQuery) {
        if (customerSearchQuery.isBlank()) {
            customers.take(8)
        } else {
            val q = customerSearchQuery.trim().lowercase()
            customers.filter { it.name.lowercase().contains(q) || it.phone.contains(q) }
        }
    }

    // Filter products based on search query
    val filteredProducts = remember(availableProducts, productSearchQuery) {
        if (productSearchQuery.isBlank()) {
            emptyList()
        } else {
            val q = productSearchQuery.trim().lowercase()
            availableProducts.filter {
                it.name.lowercase().contains(q) ||
                it.sku.lowercase().contains(q) ||
                it.barcode.lowercase().contains(q)
            }
        }
    }

    // Totals calculation (No GST)
    val subtotalPaise = remember(lineItems.toList()) {
        lineItems.sumOf { it.lineTotalPaise }
    }

    val discountPaise = remember(discountText) {
        val discountRupees = discountText.toDoubleOrNull() ?: 0.0
        (discountRupees * 100).toLong().coerceAtLeast(0)
    }

    val enteredPreviousBalancePaise = remember(manualPreviousBalanceText) {
        val clean = manualPreviousBalanceText.trim().replace(",", "")
        val rupees = clean.toDoubleOrNull() ?: 0.0
        (rupees * 100).toLong().coerceAtLeast(0L)
    }

    val appliedPreviousBalancePaise = if (includePreviousBalance) {
        enteredPreviousBalancePaise
    } else 0L

    val totalAmountPaise = remember(subtotalPaise, discountPaise, appliedPreviousBalancePaise) {
        (subtotalPaise - discountPaise + appliedPreviousBalancePaise).coerceAtLeast(0)
    }

    var paidAmountText by remember(editingInvoice?.id) {
        mutableStateOf(
            if (editingInvoice != null) String.format(Locale.ENGLISH, "%.2f", editingInvoice.paidPaise / 100.0)
            else ""
        )
    }
    LaunchedEffect(totalAmountPaise) {
        if (!isEditing) {
            paidAmountText = String.format(Locale.ENGLISH, "%.2f", totalAmountPaise / 100.0)
        }
    }

    var errorMessage by remember { mutableStateOf<String?>(null) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = BillProTheme.colors.secondaryBackground
    ) {
        Scaffold(
            topBar = {
                Surface(
                    color = Color.White,
                    shadowElevation = 3.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 760.dp)
                                .align(Alignment.Center),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IconButton(
                                    onClick = onDismiss,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Close",
                                        tint = BillProTheme.colors.primaryText
                                    )
                                }

                                Text(
                                    text = if (isEditing) "Edit Bill" else "Create New Bill",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = BillProTheme.colors.primaryText
                                )
                            }

                            Surface(
                                color = BillProTheme.colors.primaryYellow,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = invoiceNumber,
                                    color = Color(0xFF191919),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                Surface(
                    color = Color.White,
                    shadowElevation = 10.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 760.dp)
                                .align(Alignment.Center),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "Total Payable",
                                    fontSize = 11.sp,
                                    color = BillProTheme.colors.secondaryText
                                )
                                Text(
                                    text = "₹" + String.format(Locale.ENGLISH, "%,.2f", totalAmountPaise / 100.0),
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = BillProTheme.colors.primaryText
                                )
                            }

                            Button(
                                onClick = {
                                    if (lineItems.isEmpty()) {
                                        errorMessage = "Please add at least one item to the invoice"
                                        return@Button
                                    }
                                    if (lineItems.any { it.quantity <= 0.0 }) {
                                        errorMessage = "Item quantity must be greater than zero"
                                        return@Button
                                    }

                                    val paidRupees = paidAmountText.toDoubleOrNull() ?: 0.0
                                    val paidPaise = (paidRupees * 100).toLong().coerceIn(0, totalAmountPaise)

                                    val status = when {
                                        paidPaise >= totalAmountPaise && totalAmountPaise > 0 -> "PAID"
                                        paidPaise > 0 -> "PARTIAL"
                                        else -> "UNPAID"
                                    }

                                    val billCreatedAtEpochMs = when (billDateOption) {
                                        "ORIGINAL" -> editingInvoice?.createdAtEpochMs ?: System.currentTimeMillis()
                                        "YESTERDAY" -> {
                                            val cal = Calendar.getInstance()
                                            cal.add(Calendar.DAY_OF_YEAR, -1)
                                            cal.timeInMillis
                                        }
                                        else -> System.currentTimeMillis()
                                    }

                                    val invoice = if (isEditing) {
                                        editingInvoice!!.copy(
                                            customerId = selectedCustomerId,
                                            createdAtEpochMs = billCreatedAtEpochMs,
                                            subtotalPaise = subtotalPaise,
                                            discountPaise = discountPaise,
                                            previousBalancePaise = appliedPreviousBalancePaise,
                                            totalPaise = totalAmountPaise,
                                            paidPaise = paidPaise,
                                            status = status,
                                            notes = notes.trim()
                                        )
                                    } else {
                                        InvoiceEntity(
                                            businessId = businessId,
                                            invoiceNumber = invoiceNumber.trim(),
                                            customerId = selectedCustomerId,
                                            createdAtEpochMs = billCreatedAtEpochMs,
                                            placeOfSupplyStateCode = "",
                                            isInterState = false,
                                            subtotalPaise = subtotalPaise,
                                            cgstPaise = 0L,
                                            sgstPaise = 0L,
                                            igstPaise = 0L,
                                            discountPaise = discountPaise,
                                            previousBalancePaise = appliedPreviousBalancePaise,
                                            totalPaise = totalAmountPaise,
                                            paidPaise = paidPaise,
                                            status = status,
                                            notes = notes.trim()
                                        )
                                    }

                                    val dbLines = lineItems.map { item ->
                                        InvoiceLineEntity(
                                            invoiceId = editingInvoice?.id ?: 0L,
                                            businessId = businessId,
                                            productId = item.product?.id,
                                            description = item.description,
                                            quantity = item.quantity,
                                            unitPricePaise = item.unitPricePaise,
                                            unit = item.unit.ifBlank { "pcs" },
                                            gstRatePercent = 0.0,
                                            taxableValuePaise = item.lineTotalPaise,
                                            taxPaise = 0L,
                                            lineTotalPaise = item.lineTotalPaise
                                        )
                                    }

                                    coroutineScope.launch {
                                        if (isEditing) {
                                            dao.updateInvoiceWithLines(
                                                invoice = invoice,
                                                lines = dbLines
                                            )
                                            onInvoiceCreated(invoice.id)
                                        } else {
                                            val newInvoiceId = dao.createInvoiceWithLines(
                                                invoice = invoice,
                                                lines = dbLines,
                                                decrementStock = true,
                                                recordCashbook = true
                                            )
                                            onInvoiceCreated(newInvoiceId)
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BillProTheme.colors.primaryYellow,
                                    contentColor = Color(0xFF191919)
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .padding(start = 16.dp)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (isEditing) "Update Bill & Save" else "Generate Bill & Save",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 760.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (errorMessage != null) {
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = Color(0xFFFFEBEE),
                                shape = RoundedCornerShape(8.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFFCDD2))
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Error, contentDescription = null, tint = Color(0xFFD32F2F), modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(errorMessage!!, color = Color(0xFFB71C1C), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    // Bill Date Selector (Today / Yesterday)
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White,
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEBE8E0)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "BILL DATE",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = BillProTheme.colors.secondaryText,
                                        letterSpacing = 1.sp
                                    )
                                    val formattedDate = remember(billDateOption, editingInvoice?.createdAtEpochMs) {
                                        if (billDateOption == "ORIGINAL" && editingInvoice != null) {
                                            SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(editingInvoice.createdAtEpochMs))
                                        } else {
                                            val cal = Calendar.getInstance()
                                            if (billDateOption == "YESTERDAY") cal.add(Calendar.DAY_OF_YEAR, -1)
                                            SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(cal.time)
                                        }
                                    }
                                    Text(
                                        text = formattedDate,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = BillProTheme.colors.primaryText
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (isEditing) {
                                        FilterChip(
                                            selected = billDateOption == "ORIGINAL",
                                            onClick = { billDateOption = "ORIGINAL" },
                                            label = { Text("Original", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = BillProTheme.colors.primaryYellow,
                                                selectedLabelColor = Color(0xFF191919),
                                                containerColor = Color(0xFFF7F6F2),
                                                labelColor = Color(0xFF555555)
                                            )
                                        )
                                    }
                                    FilterChip(
                                        selected = billDateOption == "TODAY",
                                        onClick = { billDateOption = "TODAY" },
                                        label = { Text("Today", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = BillProTheme.colors.primaryYellow,
                                            selectedLabelColor = Color(0xFF191919),
                                            containerColor = Color(0xFFF7F6F2),
                                            labelColor = Color(0xFF555555)
                                        )
                                    )
                                    FilterChip(
                                        selected = billDateOption == "YESTERDAY",
                                        onClick = { billDateOption = "YESTERDAY" },
                                        label = { Text("Yesterday", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = BillProTheme.colors.primaryYellow,
                                            selectedLabelColor = Color(0xFF191919),
                                            containerColor = Color(0xFFF7F6F2),
                                            labelColor = Color(0xFF555555)
                                        )
                                    )
                                }
                            }
                        }
                    }

                    // 1. Customer Section with Search Bar
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White,
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEBE8E0)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "CUSTOMER",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = BillProTheme.colors.secondaryText,
                                    letterSpacing = 1.sp
                                )

                                if (selectedCustomer != null) {
                                    // Selected Customer Card
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = Color(0xFFFFF9E6),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, BillProTheme.colors.primaryYellow),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(36.dp)
                                                        .background(Color(0xFFFFC928), CircleShape),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        Icons.Default.Person,
                                                        contentDescription = null,
                                                        tint = Color(0xFF191919),
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                                Column {
                                                    Text(
                                                        text = selectedCustomer.name,
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color(0xFF191919)
                                                    )
                                                    if (selectedCustomer.phone.isNotBlank()) {
                                                        Text(
                                                            text = selectedCustomer.phone,
                                                            fontSize = 11.sp,
                                                            color = Color(0xFF666666)
                                                        )
                                                    }
                                                    if (customerPastBalancePaise > 0) {
                                                        Text(
                                                            text = "Past Dues: ₹" + String.format(Locale.ENGLISH, "%,.2f", customerPastBalancePaise / 100.0),
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = Color(0xFFE99A28)
                                                        )
                                                    }
                                                }
                                            }

                                            TextButton(onClick = {
                                                hasUserChangedCustomerInEdit = true
                                                selectedCustomerId = null
                                            }) {
                                                Text("Change", color = Color(0xFF191919), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                } else {
                                    // Customer Search Bar
                                    OutlinedTextField(
                                        value = customerSearchQuery,
                                        onValueChange = { customerSearchQuery = it },
                                        placeholder = { Text("Search customer by name or phone...", fontSize = 13.sp) },
                                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = Color(0xFF888888)) },
                                        trailingIcon = {
                                            if (customerSearchQuery.isNotBlank()) {
                                                IconButton(onClick = { customerSearchQuery = "" }) {
                                                    Icon(Icons.Default.Close, contentDescription = "Clear", tint = Color(0xFF888888))
                                                }
                                            }
                                        },
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    // Quick Customer Options Chips
                                    LazyRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        item {
                                            FilterChip(
                                                selected = selectedCustomerId == null,
                                                onClick = {
                                                    hasUserChangedCustomerInEdit = true
                                                    selectedCustomerId = null
                                                },
                                                label = { Text("Walk-in / Cash", fontWeight = FontWeight.SemiBold) },
                                                leadingIcon = { Icon(Icons.Default.PersonOutline, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                            )
                                        }

                                        items(filteredCustomers) { cust ->
                                            FilterChip(
                                                selected = selectedCustomerId == cust.id,
                                                onClick = {
                                                    hasUserChangedCustomerInEdit = true
                                                    selectedCustomerId = cust.id
                                                    customerSearchQuery = ""
                                                },
                                                label = { Text(cust.name) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. Product Search & Add Section
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White,
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEBE8E0)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "ADD ITEMS / PRODUCTS",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = BillProTheme.colors.secondaryText,
                                        letterSpacing = 1.sp
                                    )

                                    TextButton(
                                        onClick = { isBrowseCatalogOpen = !isBrowseCatalogOpen },
                                        contentPadding = PaddingValues(0.dp)
                                    ) {
                                        Icon(
                                            if (isBrowseCatalogOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            if (isBrowseCatalogOpen) "Hide Catalog" else "Browse Catalog (${availableProducts.size})",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }

                                // Search Bar for Items
                                OutlinedTextField(
                                    value = productSearchQuery,
                                    onValueChange = { productSearchQuery = it },
                                    placeholder = { Text("Search item by name, barcode or SKU...", fontSize = 13.sp) },
                                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = Color(0xFF888888)) },
                                    trailingIcon = {
                                        if (productSearchQuery.isNotBlank()) {
                                            IconButton(onClick = { productSearchQuery = "" }) {
                                                Icon(Icons.Default.Close, contentDescription = "Clear", tint = Color(0xFF888888))
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                // Product search results or browse list
                                val productsToShow = if (productSearchQuery.isNotBlank()) {
                                    filteredProducts
                                } else if (isBrowseCatalogOpen) {
                                    availableProducts
                                } else {
                                    emptyList()
                                }

                                if (productsToShow.isNotEmpty()) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        productsToShow.take(8).forEach { prod ->
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = Color(0xFFF9F9F8),
                                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEBE8E0)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable {
                                                            val existingIndex = lineItems.indexOfFirst { it.product?.id == prod.id }
                                                            if (existingIndex >= 0) {
                                                                val existing = lineItems[existingIndex]
                                                                val newQ = existing.quantity + 1.0
                                                                lineItems[existingIndex] = existing.copy(
                                                                    quantity = newQ,
                                                                    quantityText = if (newQ % 1.0 == 0.0) newQ.toInt().toString() else "%.2f".format(Locale.ENGLISH, newQ)
                                                                )
                                                            } else {
                                                                lineItems.add(
                                                                    DraftLineItem(
                                                                        product = prod,
                                                                        description = prod.name,
                                                                        quantity = 1.0,
                                                                        unitPricePaise = prod.salePricePaise,
                                                                        unit = prod.unit.ifBlank { "pcs" },
                                                                        quantityText = "1"
                                                                    )
                                                                )
                                                            }
                                                        }
                                                        .padding(10.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(prod.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF191919))
                                                        Text(
                                                            "Stock: ${prod.stockQuantity} ${prod.unit} • ₹${String.format(Locale.ENGLISH, "%.2f", prod.salePricePaise / 100.0)}",
                                                            fontSize = 11.sp,
                                                            color = Color(0xFF666666)
                                                        )
                                                    }

                                                    FilledTonalButton(
                                                        onClick = {
                                                            val existingIndex = lineItems.indexOfFirst { it.product?.id == prod.id }
                                                            if (existingIndex >= 0) {
                                                                val existing = lineItems[existingIndex]
                                                                val newQ = existing.quantity + 1.0
                                                                lineItems[existingIndex] = existing.copy(
                                                                    quantity = newQ,
                                                                    quantityText = if (newQ % 1.0 == 0.0) newQ.toInt().toString() else "%.2f".format(Locale.ENGLISH, newQ)
                                                                )
                                                            } else {
                                                                lineItems.add(
                                                                    DraftLineItem(
                                                                        product = prod,
                                                                        description = prod.name,
                                                                        quantity = 1.0,
                                                                        unitPricePaise = prod.salePricePaise,
                                                                        unit = prod.unit.ifBlank { "pcs" },
                                                                        quantityText = "1"
                                                                    )
                                                                )
                                                            }
                                                        },
                                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                        shape = RoundedCornerShape(8.dp)
                                                    ) {
                                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("Add", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3. Bill Items Section with Direct Unit Input Box
                    item {
                        Text(
                            text = "BILL ITEMS (${lineItems.size})",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = BillProTheme.colors.secondaryText,
                            letterSpacing = 1.sp
                        )
                    }

                    if (lineItems.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color.White,
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEBE8E0)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "No items added yet. Search items above to add to bill.",
                                        fontSize = 12.sp,
                                        color = Color(0xFF888888)
                                    )
                                }
                            }
                        }
                    } else {
                        items(lineItems.size) { index ->
                            val item = lineItems[index]
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color.White,
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEBE8E0)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    // Header: Serial Number (#), Item Description & Delete Button
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Surface(
                                                color = Color(0xFFFFF9E6),
                                                shape = RoundedCornerShape(6.dp),
                                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFFC928))
                                            ) {
                                                Text(
                                                    text = "#${index + 1}",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = Color(0xFF191919),
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                            Text(
                                                text = item.description,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF191919),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        IconButton(
                                            onClick = { lineItems.removeAt(index) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.DeleteOutline,
                                                contentDescription = "Remove Item",
                                                tint = Color(0xFFE34B4B),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }

                                    // Editable Inputs: Rate (₹) & Units (Qty) side-by-side, plus line total
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        // Editable Rate (₹)
                                        OutlinedTextField(
                                            value = item.rateText,
                                            onValueChange = { newRateStr ->
                                                val filtered = newRateStr.filter { it.isDigit() || it == '.' }
                                                val rateRupees = filtered.toDoubleOrNull() ?: 0.0
                                                val ratePaise = (rateRupees * 100).toLong().coerceAtLeast(0L)
                                                lineItems[index] = item.copy(
                                                    unitPricePaise = ratePaise,
                                                    rateText = filtered
                                                )
                                            },
                                            label = { Text("Rate (₹)", fontSize = 11.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier.weight(1.1f),
                                            textStyle = LocalTextStyle.current.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp
                                            ),
                                            shape = RoundedCornerShape(8.dp)
                                        )

                                        // Editable Units / Quantity
                                        OutlinedTextField(
                                            value = item.quantityText,
                                            onValueChange = { newQStr ->
                                                val filtered = newQStr.filter { it.isDigit() || it == '.' }
                                                val parsedQ = filtered.toDoubleOrNull() ?: 0.0
                                                lineItems[index] = item.copy(
                                                    quantity = parsedQ,
                                                    quantityText = filtered
                                                )
                                            },
                                            label = { Text("Qty (${item.unit})", fontSize = 11.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier.weight(1.1f),
                                            textStyle = LocalTextStyle.current.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp
                                            ),
                                            shape = RoundedCornerShape(8.dp)
                                        )

                                        // Line Total
                                        Column(
                                            horizontalAlignment = Alignment.End,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(start = 2.dp)
                                        ) {
                                            Text(
                                                text = "Total",
                                                fontSize = 10.sp,
                                                color = Color(0xFF888888),
                                                fontWeight = FontWeight.Medium
                                            )
                                            Text(
                                                text = "₹" + String.format(Locale.ENGLISH, "%,.2f", item.lineTotalPaise / 100.0),
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = Color(0xFF191919),
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }

                                    // Quick Unit Selector Chips for this line item (kg, ltr, pcs, etc.)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Unit:", fontSize = 10.sp, color = Color(0xFF888888), fontWeight = FontWeight.Bold)
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            listOf("pcs", "kg", "ltr", "gm", "ml", "box", "pack", "mtr").forEach { u ->
                                                item {
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = if (item.unit.equals(u, ignoreCase = true)) Color(0xFFFFC928) else Color(0xFFF2F0E8),
                                                        modifier = Modifier.clickable {
                                                            lineItems[index] = item.copy(unit = u)
                                                        }
                                                    ) {
                                                        Text(
                                                            text = u,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = if (item.unit.equals(u, ignoreCase = true)) Color(0xFF191919) else Color(0xFF666666),
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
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

                    // 4. Customer Previous Balance (Auto-Calculated + Manual Entry/Override)
                    item {
                        Surface(
                            color = BillProTheme.colors.cardBackground,
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, BillProTheme.colors.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(
                                                Icons.Default.AccountBalanceWallet,
                                                contentDescription = null,
                                                tint = if (includePreviousBalance && appliedPreviousBalancePaise > 0) Color(0xFFE99A28) else BillProTheme.colors.textSecondary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text("Previous Balance", color = BillProTheme.colors.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        }
                                        if (selectedCustomer != null) {
                                            if (customerPastBalancePaise > 0) {
                                                Text(
                                                    "System Outstanding: ₹" + String.format(Locale.ENGLISH, "%,.2f", customerPastBalancePaise / 100.0),
                                                    color = Color(0xFFE99A28),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            } else {
                                                Text("Customer has no past dues (₹0.00)", color = BillProTheme.colors.muted, fontSize = 11.sp)
                                            }
                                        } else {
                                            Text("Walk-in / Cash (Manual balance optional)", color = BillProTheme.colors.muted, fontSize = 11.sp)
                                        }
                                    }

                                    Switch(
                                        checked = includePreviousBalance,
                                        onCheckedChange = { checked ->
                                            includePreviousBalance = checked
                                            if (checked && (manualPreviousBalanceText.isBlank() || manualPreviousBalanceText == "0")) {
                                                if (customerPastBalancePaise > 0) {
                                                    manualPreviousBalanceText = if (customerPastBalancePaise % 100 == 0L) (customerPastBalancePaise / 100).toString() else String.format(Locale.ENGLISH, "%.2f", customerPastBalancePaise / 100.0)
                                                }
                                            }
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color(0xFF191919),
                                            checkedTrackColor = BillProTheme.colors.accent
                                        )
                                    )
                                }

                                // Editable Previous Balance Input Field
                                OutlinedTextField(
                                    value = manualPreviousBalanceText,
                                    onValueChange = { input ->
                                        if (input.isEmpty() || input.matches(Regex("""^\d*\.?\d*$"""))) {
                                            manualPreviousBalanceText = input
                                            isManualBalanceOverridden = true
                                            val num = input.toDoubleOrNull() ?: 0.0
                                            if (num > 0 && !includePreviousBalance) {
                                                includePreviousBalance = true
                                            }
                                        }
                                    },
                                    label = { Text("Previous Balance Amount (₹)", fontSize = 12.sp) },
                                    leadingIcon = {
                                        Text("₹", color = BillProTheme.colors.textSecondary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    },
                                    trailingIcon = {
                                        if (manualPreviousBalanceText.isNotBlank() && manualPreviousBalanceText != "0") {
                                            IconButton(onClick = {
                                                manualPreviousBalanceText = "0"
                                                isManualBalanceOverridden = true
                                                includePreviousBalance = false
                                            }) {
                                                Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = BillProTheme.colors.accent,
                                        unfocusedBorderColor = BillProTheme.colors.cardBorder
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                // Action chips row
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (selectedCustomer != null && customerPastBalancePaise > 0 && isManualBalanceOverridden) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = Color(0xFFFAF6E5),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, BillProTheme.colors.accent),
                                            modifier = Modifier.clickable {
                                                manualPreviousBalanceText = if (customerPastBalancePaise % 100 == 0L) (customerPastBalancePaise / 100).toString() else String.format(Locale.ENGLISH, "%.2f", customerPastBalancePaise / 100.0)
                                                isManualBalanceOverridden = false
                                                includePreviousBalance = true
                                            }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(12.dp), tint = Color(0xFF191919))
                                                Text("Reset to System (₹" + String.format(Locale.ENGLISH, "%,.2f", customerPastBalancePaise / 100.0) + ")", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF191919))
                                            }
                                        }
                                    }

                                    if (appliedPreviousBalancePaise > 0) {
                                        Text(
                                            text = "Applying +₹" + String.format(Locale.ENGLISH, "%,.2f", appliedPreviousBalancePaise / 100.0) + " to bill",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFFE99A28)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 5. Discount & Notes
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White,
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEBE8E0)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("DISCOUNT & BILL NOTES", color = BillProTheme.colors.secondaryText, fontSize = 11.sp, fontWeight = FontWeight.Bold)

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = discountText,
                                        onValueChange = { discountText = it },
                                        label = { Text("Discount (₹)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                        shape = RoundedCornerShape(8.dp)
                                    )

                                    OutlinedTextField(
                                        value = notes,
                                        onValueChange = { notes = it },
                                        label = { Text("Notes (Optional)") },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 6. Summary Breakdown
                    item {
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(14.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEBE8E0)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("FINANCIAL BREAKDOWN", color = BillProTheme.colors.secondaryText, fontSize = 11.sp, fontWeight = FontWeight.Bold)

                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Items Subtotal:", color = BillProTheme.colors.secondaryText, fontSize = 12.sp)
                                    Text("₹" + String.format(Locale.ENGLISH, "%,.2f", subtotalPaise / 100.0), color = BillProTheme.colors.primaryText, fontSize = 12.sp)
                                }

                                if (discountPaise > 0) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Discount:", color = BillProTheme.colors.secondaryText, fontSize = 12.sp)
                                        Text("- ₹" + String.format(Locale.ENGLISH, "%,.2f", discountPaise / 100.0), color = Color(0xFF24A36A), fontSize = 12.sp)
                                    }
                                }

                                if (appliedPreviousBalancePaise > 0) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Previous Balance:", color = Color(0xFFE99A28), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Text("+ ₹" + String.format(Locale.ENGLISH, "%,.2f", appliedPreviousBalancePaise / 100.0), color = Color(0xFFE99A28), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                HorizontalDivider(color = Color(0xFFEBE8E0))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("NET PAYABLE:", color = BillProTheme.colors.primaryText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        "₹" + String.format(Locale.ENGLISH, "%,.2f", totalAmountPaise / 100.0),
                                        color = BillProTheme.colors.primaryText,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }

                    // 7. Payment Mode & Collection
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White,
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEBE8E0)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("PAYMENT COLLECTION", color = BillProTheme.colors.secondaryText, fontSize = 11.sp, fontWeight = FontWeight.Bold)

                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = paidAmountText,
                                        onValueChange = { paidAmountText = it },
                                        label = { Text("Amount Paid (₹)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                        shape = RoundedCornerShape(8.dp)
                                    )

                                    Column(modifier = Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("Mode:", color = Color(0xFF777777), fontSize = 10.sp)
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            listOf("Cash", "UPI", "Credit").forEach { mode ->
                                                FilterChip(
                                                    selected = paymentMode == mode,
                                                    onClick = { paymentMode = mode },
                                                    label = { Text(mode, fontSize = 10.sp) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------------------
// INVOICE DETAIL & PDF SHARING / DOWNLOAD DIALOG
// -----------------------------------------------------------------------------------------
@Composable
private fun InvoiceDetailDialog(
    dao: BillProDao,
    businessId: String = "default_biz",
    invoice: InvoiceEntity,
    customer: CustomerEntity?,
    onDismiss: () -> Unit,
    onPrintReceipt: (InvoiceEntity) -> Unit = {},
    onRecordPayment: () -> Unit,
    onEditInvoice: (InvoiceEntity) -> Unit = {},
    onCancelInvoice: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var lines by remember { mutableStateOf<List<InvoiceLineEntity>>(emptyList()) }

    LaunchedEffect(invoice.id) {
        lines = dao.getInvoiceLines(invoice.id, businessId)
    }

    val dateStr = remember(invoice.createdAtEpochMs) {
        SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(invoice.createdAtEpochMs))
    }

    val balanceDue = (invoice.totalPaise - invoice.paidPaise).coerceAtLeast(0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(invoice.invoiceNumber, color = BillProTheme.colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(dateStr, color = BillProTheme.colors.muted, fontSize = 11.sp)
                }
                Surface(
                    color = if (invoice.status == "PAID") BillProTheme.colors.successContainer else BillProTheme.colors.warningContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        invoice.status,
                        color = if (invoice.status == "PAID") BillProTheme.colors.success else BillProTheme.colors.warning,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Customer Details
                item {
                    Surface(
                        color = BillProTheme.colors.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Billed To:", color = BillProTheme.colors.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text(customer?.name ?: "Walk-in / Cash Customer", color = BillProTheme.colors.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            if (customer != null && customer.phone.isNotBlank()) {
                                Text("Phone: ${customer.phone}", color = BillProTheme.colors.textSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }

                // Line items
                item {
                    Text("ITEMS BREAKDOWN", color = BillProTheme.colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                }

                itemsIndexed(lines) { index, line ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("${index + 1}. ${line.description}", color = BillProTheme.colors.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            val qtyText = if (line.quantity % 1.0 == 0.0) line.quantity.toInt().toString() else "%.2f".format(Locale.ENGLISH, line.quantity)
                            Text("$qtyText ${line.unit} × ₹" + String.format(Locale.ENGLISH, "%.2f", line.unitPricePaise / 100.0), color = BillProTheme.colors.muted, fontSize = 11.sp)
                        }
                        Text(
                            "₹ " + String.format(Locale.ENGLISH, "%,.2f", line.lineTotalPaise / 100.0),
                            color = BillProTheme.colors.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                item {
                    HorizontalDivider(color = BillProTheme.colors.cardBorder)
                }

                // Financials
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Subtotal", color = BillProTheme.colors.muted, fontSize = 12.sp)
                            Text("₹ " + String.format(Locale.ENGLISH, "%,.2f", invoice.subtotalPaise / 100.0), color = BillProTheme.colors.text, fontSize = 12.sp)
                        }
                        if (invoice.discountPaise > 0) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Discount", color = BillProTheme.colors.muted, fontSize = 12.sp)
                                Text("- ₹ " + String.format(Locale.ENGLISH, "%,.2f", invoice.discountPaise / 100.0), color = BillProTheme.colors.success, fontSize = 12.sp)
                            }
                        }
                        if (invoice.previousBalancePaise > 0) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Previous Balance", color = BillProTheme.colors.warning, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text("+ ₹ " + String.format(Locale.ENGLISH, "%,.2f", invoice.previousBalancePaise / 100.0), color = BillProTheme.colors.warning, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Total Amount", color = BillProTheme.colors.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text("₹ " + String.format(Locale.ENGLISH, "%,.2f", invoice.totalPaise / 100.0), color = BillProTheme.colors.text, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Amount Paid", color = BillProTheme.colors.muted, fontSize = 12.sp)
                            Text("₹ " + String.format(Locale.ENGLISH, "%,.2f", invoice.paidPaise / 100.0), color = BillProTheme.colors.success, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        if (balanceDue > 0 && invoice.status != "CANCELLED") {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Balance Due", color = BillProTheme.colors.warning, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text("₹ " + String.format(Locale.ENGLISH, "%,.2f", balanceDue / 100.0), color = BillProTheme.colors.warning, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Copy Bill for WhatsApp button
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFE8F5E9),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF81C784)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                coroutineScope.launch {
                                    val store = StoreProfile.load(context, businessId)
                                    copyBillToClipboard(context, invoice, lines, customer, store)
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.Default.ContentCopy,
                                contentDescription = null,
                                tint = Color(0xFF2E7D32),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Copy Bill",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF1B5E20)
                            )
                        }
                    }
                }

                // 80mm Thermal Receipt Print Button (Opens In-App Print Dialog)
                item {
                    Button(
                        onClick = {
                            onPrintReceipt(invoice)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = BillProTheme.colors.accent, contentColor = Color(0xFF191919)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Print", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Action Buttons: Download PDF & Share PDF
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                coroutineScope.launch {
                                    val store = StoreProfile.load(context, businessId)
                                    val pdf = InvoicePdfGenerator.generateInvoicePdf(context, invoice, lines, customer, store)
                                    val savedFile = InvoicePdfGenerator.savePdfToDownloads(context, pdf)
                                    if (savedFile != null) {
                                        Toast.makeText(context, "Invoice saved to Downloads/BillPro/${savedFile.name}", Toast.LENGTH_LONG).show()
                                    } else {
                                        Toast.makeText(context, "Failed to save PDF to Downloads", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Download PDF", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }

                        OutlinedButton(
                            onClick = {
                                coroutineScope.launch {
                                    val store = StoreProfile.load(context, businessId)
                                    val pdf = InvoicePdfGenerator.generateInvoicePdf(context, invoice, lines, customer, store)
                                    InvoicePdfGenerator.shareInvoicePdf(context, pdf)
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Share PDF", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                if (balanceDue > 0 && invoice.status != "CANCELLED") {
                    item {
                        Button(
                            onClick = onRecordPayment,
                            colors = ButtonDefaults.buttonColors(containerColor = BillProTheme.colors.accent, contentColor = Color(0xFF17130A)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Collect Payment (₹${balanceDue / 100.0})", fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (invoice.status != "CANCELLED") {
                    item {
                        OutlinedButton(
                            onClick = { onEditInvoice(invoice) },
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, BillProTheme.colors.primaryYellow),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp), tint = BillProTheme.colors.text)
                            Spacer(Modifier.width(6.dp))
                            Text("Edit Bill", color = BillProTheme.colors.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    item {
                        TextButton(
                            onClick = onCancelInvoice,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Cancel This Invoice", color = BillProTheme.colors.error, fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = BillProTheme.colors.text, fontWeight = FontWeight.Bold)
            }
        },
        containerColor = BillProTheme.colors.surface,
        shape = RoundedCornerShape(18.dp)
    )
}

@Composable
private fun RecordPaymentDialog(
    invoice: InvoiceEntity,
    onDismiss: () -> Unit,
    onConfirmPayment: (Long, String) -> Unit
) {
    val remainingPaise = (invoice.totalPaise - invoice.paidPaise).coerceAtLeast(0)
    var amountText by remember { mutableStateOf(String.format(Locale.ENGLISH, "%.2f", remainingPaise / 100.0)) }
    var paymentMode by remember { mutableStateOf("Cash") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record Payment", color = BillProTheme.colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Invoice: ${invoice.invoiceNumber}", color = BillProTheme.colors.muted, fontSize = 13.sp)
                Text(
                    "Remaining Balance: ₹" + String.format(Locale.ENGLISH, "%,.2f", remainingPaise / 100.0),
                    color = BillProTheme.colors.warning,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Payment Amount (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Payment Method", color = BillProTheme.colors.textSecondary, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Cash", "UPI", "Bank Transfer").forEach { mode ->
                            FilterChip(
                                selected = paymentMode == mode,
                                onClick = { paymentMode = mode },
                                label = { Text(mode, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amountRupees = amountText.toDoubleOrNull() ?: 0.0
                    val paise = (amountRupees * 100).toLong()
                    if (paise > 0) {
                        onConfirmPayment(paise, paymentMode)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BillProTheme.colors.accent, contentColor = Color(0xFF17130A))
            ) {
                Text("Confirm Payment", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = BillProTheme.colors.muted)
            }
        },
        containerColor = BillProTheme.colors.surface,
        shape = RoundedCornerShape(16.dp)
    )
}

// -----------------------------------------------------------------------------------------
// TEXT BILL FORMATTING & WHATSAPP COPY UTILITIES
// -----------------------------------------------------------------------------------------
private fun formatInvoiceAsText(
    invoice: InvoiceEntity,
    lines: List<InvoiceLineEntity>,
    customer: CustomerEntity?,
    store: StoreProfile
): String {
    val dateStr = SimpleDateFormat("dd/MM/yyyy hh:mm a", Locale.getDefault()).format(Date(invoice.createdAtEpochMs))
    val sb = StringBuilder()
    if (store.storeName.isNotBlank()) {
        sb.append(store.storeName.trim()).append("\n")
    }
    if (store.address.isNotBlank()) {
        sb.append(store.address.trim()).append("\n")
    }
    if (store.phone.isNotBlank()) {
        sb.append("Tel: ").append(store.phone.trim()).append("\n")
    }
    if (store.gstin.isNotBlank()) {
        sb.append("GSTIN: ").append(store.gstin.trim()).append("\n")
    }

    val divider = "--------------------------------------------"
    sb.append(divider).append("\n")
    sb.append("Inv: ").append(invoice.invoiceNumber).append("   ").append(dateStr).append("\n")
    val custName = customer?.name?.trim() ?: if (invoice.customerId == null) "Walk-in Customer" else "Customer"
    val custPhone = customer?.phone?.trim()?.takeIf { it.isNotBlank() }
    sb.append("Customer: ").append(custName).append("\n")
    if (custPhone != null) {
        sb.append("Phone:    ").append(custPhone).append("\n")
    }
    sb.append(divider).append("\n")
    sb.append(String.format(Locale.ENGLISH, "%-3s %-15s %5s %-4s %7s %8s\n", "SN", "ITEM", "QTY", "UNIT", "RATE", "AMOUNT"))
    sb.append(divider).append("\n")

    lines.forEachIndexed { index, line ->
        val sn = "${index + 1}"
        val desc = if (line.description.length > 15) line.description.take(14) + "…" else line.description
        val qtyText = if (line.quantity % 1.0 == 0.0) line.quantity.toInt().toString() else "%.2f".format(Locale.ENGLISH, line.quantity)
        val unitText = line.unit.take(4)
        val rateText = String.format(Locale.ENGLISH, "₹%.2f", line.unitPricePaise / 100.0)
        val totalText = String.format(Locale.ENGLISH, "₹%.2f", line.lineTotalPaise / 100.0)
        sb.append(String.format(Locale.ENGLISH, "%-3s %-15s %5s %-4s %7s %8s\n", sn, desc, qtyText, unitText, rateText, totalText))
    }

    sb.append(divider).append("\n")
    sb.append(String.format(Locale.ENGLISH, "%-26s %13s\n", "Subtotal", String.format(Locale.ENGLISH, "₹%.2f", invoice.subtotalPaise / 100.0)))
    if (invoice.discountPaise > 0) {
        sb.append(String.format(Locale.ENGLISH, "%-26s -%12s\n", "Discount", String.format(Locale.ENGLISH, "₹%.2f", invoice.discountPaise / 100.0)))
    }
    if (invoice.previousBalancePaise > 0) {
        sb.append(String.format(Locale.ENGLISH, "%-26s +%12s\n", "Previous Balance", String.format(Locale.ENGLISH, "₹%.2f", invoice.previousBalancePaise / 100.0)))
    }
    sb.append(divider).append("\n")
    sb.append(String.format(Locale.ENGLISH, "%-26s %13s\n", "NET TOTAL", String.format(Locale.ENGLISH, "₹%.2f", invoice.totalPaise / 100.0)))
    sb.append(String.format(Locale.ENGLISH, "%-26s %13s\n", "Amount Paid", String.format(Locale.ENGLISH, "₹%.2f", invoice.paidPaise / 100.0)))
    val balanceDue = (invoice.totalPaise - invoice.paidPaise).coerceAtLeast(0L)
    if (balanceDue > 0 && invoice.status != "CANCELLED") {
        sb.append(String.format(Locale.ENGLISH, "%-26s %13s\n", "Balance Due", String.format(Locale.ENGLISH, "₹%.2f", balanceDue / 100.0)))
    }
    sb.append(divider).append("\n")
    if (store.termsAndConditions.isNotBlank()) {
        sb.append(store.termsAndConditions.trim()).append("\n")
    }
    sb.append("Thank you for your business!\n")
    return sb.toString()
}

private fun copyBillToClipboard(
    context: Context,
    invoice: InvoiceEntity,
    lines: List<InvoiceLineEntity>,
    customer: CustomerEntity?,
    store: StoreProfile
) {
    val text = formatInvoiceAsText(invoice, lines, customer, store)
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("Invoice ${invoice.invoiceNumber}", text)
    clipboard.setPrimaryClip(clip)
    Toast.makeText(context, "Bill copied to clipboard", Toast.LENGTH_SHORT).show()
}
