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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
                        if (wasEditing) "Invoice updated successfully" else "Invoice saved successfully"
                    )
                }
            },
            onInvoiceCreatedAndPrint = { invoiceId ->
                isCreateDialogOpen = false
                invoiceToEdit = null
                coroutineScope.launch {
                    val created = dao.getInvoiceById(invoiceId, businessId)
                    if (created != null) {
                        printLines = dao.getInvoiceLines(created.id, businessId)
                        storeProfileState = StoreProfile.load(context, businessId)
                        invoiceForPrintPreview = created
                    }
                }
            },
            onInvoiceCreatedAndShare = { invoiceId ->
                isCreateDialogOpen = false
                invoiceToEdit = null
                coroutineScope.launch {
                    val created = dao.getInvoiceById(invoiceId, businessId)
                    if (created != null) {
                        val lines = dao.getInvoiceLines(created.id, businessId)
                        val store = StoreProfile.load(context, businessId)
                        val cust = created.customerId?.let { customerMap[it] }
                        val pdf = InvoicePdfGenerator.generateInvoicePdf(context, created, lines, cust, store)
                        InvoicePdfGenerator.shareInvoicePdf(context, pdf)
                    }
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
    onInvoiceCreated: (Long) -> Unit,
    onInvoiceCreatedAndPrint: (Long) -> Unit = onInvoiceCreated,
    onInvoiceCreatedAndShare: (Long) -> Unit = onInvoiceCreated
) {
    val isEditing = editingInvoice != null
    val coroutineScope = rememberCoroutineScope()
    val availableProducts by dao.observeProducts(businessId).collectAsState(initial = emptyList())

    var billDateOption by remember(editingInvoice?.id) {
        mutableStateOf(if (editingInvoice != null) "ORIGINAL" else "TODAY")
    }
    var isDateMenuOpen by remember { mutableStateOf(false) }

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
    var customerSearchQuery by remember(editingInvoice?.id) { mutableStateOf("") }
    var isCustomerDropdownOpen by remember { mutableStateOf(false) }

    // Inline Item Entry state (matches clean single-screen UI)
    var draftProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var draftDescription by remember { mutableStateOf("") }
    var draftQtyText by remember { mutableStateOf("1") }
    var draftUnit by remember { mutableStateOf("pcs") }
    var draftRateText by remember { mutableStateOf("") }
    var isUnitMenuOpen by remember { mutableStateOf(false) }
    var isProductDropdownOpen by remember { mutableStateOf(false) }
    var isCatalogDialogOpen by remember { mutableStateOf(false) }

    var discountText by remember(editingInvoice?.id) {
        val initialDiscount = editingInvoice?.discountPaise ?: 0L
        mutableStateOf(
            if (initialDiscount > 0L) String.format(Locale.ENGLISH, "%.2f", initialDiscount / 100.0)
            else "0.00"
        )
    }
    var discountPercentText by remember(editingInvoice?.id) { mutableStateOf("0.00") }
    var paymentMode by remember(editingInvoice?.id) {
        mutableStateOf(
            if (editingInvoice != null && editingInvoice.paidPaise < editingInvoice.totalPaise) "Credit"
            else "Cash"
        )
    }
    var notes by remember(editingInvoice?.id) { mutableStateOf(editingInvoice?.notes ?: "") }
    var isNoteEditorVisible by remember(editingInvoice?.id) {
        mutableStateOf(!editingInvoice?.notes.isNullOrBlank())
    }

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
            }
        } else {
            customerPastBalancePaise = 0L
            if (!isEditing || hasUserChangedCustomerInEdit) {
                includePreviousBalance = false
                manualPreviousBalanceText = "0"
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

    val filteredCustomers = remember(customers, customerSearchQuery) {
        if (customerSearchQuery.isBlank()) {
            customers.take(8)
        } else {
            val q = customerSearchQuery.trim().lowercase()
            customers.filter { it.name.lowercase().contains(q) || it.phone.contains(q) }.take(8)
        }
    }

    val filteredProducts = remember(availableProducts, draftDescription) {
        if (draftDescription.isBlank()) {
            emptyList()
        } else {
            val q = draftDescription.trim().lowercase()
            availableProducts.filter {
                it.name.lowercase().contains(q) ||
                    it.sku.lowercase().contains(q) ||
                    it.barcode.lowercase().contains(q)
            }.take(6)
        }
    }

    // Totals calculation
    val subtotalPaise = remember(lineItems.toList()) {
        lineItems.sumOf { it.lineTotalPaise }
    }

    val discountPaise = remember(discountText) {
        val discountRupees = discountText.toDoubleOrNull() ?: 0.0
        (discountRupees * 100).toLong().coerceAtLeast(0L)
    }

    LaunchedEffect(editingInvoice?.id, subtotalPaise) {
        if (editingInvoice != null && subtotalPaise > 0L && discountPaise > 0L) {
            val pct = (discountPaise.toDouble() / subtotalPaise.toDouble()) * 100.0
            discountPercentText = String.format(Locale.ENGLISH, "%.2f", pct)
        }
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
        (subtotalPaise - discountPaise + appliedPreviousBalancePaise).coerceAtLeast(0L)
    }

    var paidAmountText by remember(editingInvoice?.id) {
        mutableStateOf(
            if (editingInvoice != null) String.format(Locale.ENGLISH, "%.2f", editingInvoice.paidPaise / 100.0)
            else ""
        )
    }
    LaunchedEffect(totalAmountPaise, paymentMode) {
        if (!isEditing) {
            paidAmountText = if (paymentMode == "Credit") "0.00" else String.format(Locale.ENGLISH, "%.2f", totalAmountPaise / 100.0)
        }
    }

    var errorMessage by remember { mutableStateOf<String?>(null) }

    val unitOptions = remember { listOf("pcs", "kg", "ltr", "gm", "ml", "box", "pack", "mtr", "dozen", "bag") }

    fun addDraftItem(): Boolean {
        val desc = draftDescription.trim()
        if (desc.isBlank()) {
            errorMessage = "Enter item description"
            return false
        }
        val qty = draftQtyText.toDoubleOrNull() ?: 0.0
        if (qty <= 0.0) {
            errorMessage = "Quantity must be greater than 0"
            return false
        }
        val rateRupees = draftRateText.toDoubleOrNull() ?: (draftProduct?.salePricePaise?.div(100.0) ?: 0.0)
        val ratePaise = (rateRupees * 100).toLong().coerceAtLeast(0L)

        lineItems.add(
            DraftLineItem(
                product = draftProduct,
                description = desc,
                quantity = qty,
                unitPricePaise = ratePaise,
                unit = draftUnit.ifBlank { "pcs" }
            )
        )
        draftProduct = null
        draftDescription = ""
        draftQtyText = "1"
        draftUnit = "pcs"
        draftRateText = ""
        isProductDropdownOpen = false
        errorMessage = null
        return true
    }

    fun saveInvoice(onSaved: (Long) -> Unit) {
        // Auto-add pending draft item if user filled it and directly tapped Save/Print/Share
        if (draftDescription.isNotBlank()) {
            if (!addDraftItem()) return
        }
        if (lineItems.isEmpty()) {
            errorMessage = "Please add at least one item"
            return
        }
        if (lineItems.any { it.quantity <= 0.0 }) {
            errorMessage = "Item quantity must be greater than zero"
            return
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
                dao.updateInvoiceWithLines(invoice = invoice, lines = dbLines)
                onSaved(invoice.id)
            } else {
                val newInvoiceId = dao.createInvoiceWithLines(
                    invoice = invoice,
                    lines = dbLines,
                    decrementStock = true,
                    recordCashbook = true
                )
                onSaved(newInvoiceId)
            }
        }
    }

    val primaryYellow = BillProTheme.colors.primaryYellow
    val accentAmber = Color(0xFFB4690E)
    val summaryTint = Color(0xFFFAF6E5)
    val rowTint = Color(0xFFFAF8F0)

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp)
            ) {
                // 1. Clean Top Bar ("Invoice", invoice number, "AC" clear)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = Color(0xFF191919))
                        }
                        Text(
                            text = if (isEditing) "Edit Invoice" else "Invoice",
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF191919)
                        )
                        Surface(
                            color = BillProTheme.colors.primaryYellow,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = invoiceNumber,
                                color = Color(0xFF191919),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (!isEditing) {
                            TextButton(
                                onClick = {
                                    lineItems.clear()
                                    selectedCustomerId = null
                                    customerSearchQuery = ""
                                    draftProduct = null
                                    draftDescription = ""
                                    draftQtyText = "1"
                                    draftUnit = "pcs"
                                    draftRateText = ""
                                    discountText = "0.00"
                                    discountPercentText = "0.00"
                                    manualPreviousBalanceText = "0"
                                    includePreviousBalance = false
                                    notes = ""
                                    errorMessage = null
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text("AC", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = Color(0xFF191919))
                            }
                        }
                    }
                }

                // 2. Customer Name Pill + Date Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = Color(0xFFF7F5EC),
                            border = if (selectedCustomer != null) androidx.compose.foundation.BorderStroke(1.dp, primaryYellow) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { isCustomerDropdownOpen = true }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Default.PersonOutline,
                                    contentDescription = null,
                                    tint = if (selectedCustomer != null) accentAmber else Color(0xFF777777),
                                    modifier = Modifier.size(18.dp)
                                )
                                if (selectedCustomer != null) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = selectedCustomer.name,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF191919),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (selectedCustomer.phone.isNotBlank() || customerPastBalancePaise > 0) {
                                            val sub = buildString {
                                                if (selectedCustomer.phone.isNotBlank()) append(selectedCustomer.phone)
                                                if (customerPastBalancePaise > 0) {
                                                    if (isNotEmpty()) append(" • ")
                                                    append("Due ₹" + String.format(Locale.ENGLISH, "%,.0f", customerPastBalancePaise / 100.0))
                                                }
                                            }
                                            Text(sub, fontSize = 10.sp, color = Color(0xFF6B778C), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Clear customer",
                                        tint = Color(0xFF6B778C),
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable {
                                                hasUserChangedCustomerInEdit = true
                                                selectedCustomerId = null
                                                customerSearchQuery = ""
                                            }
                                    )
                                } else {
                                    Box(modifier = Modifier.weight(1f)) {
                                        if (customerSearchQuery.isEmpty()) {
                                            Text(
                                                text = "Customer Name",
                                                color = Color(0xFF8C96A5),
                                                fontSize = 14.sp
                                            )
                                        }
                                        BasicTextField(
                                            value = customerSearchQuery,
                                            onValueChange = {
                                                customerSearchQuery = it
                                                isCustomerDropdownOpen = true
                                            },
                                            singleLine = true,
                                            textStyle = TextStyle(fontSize = 14.sp, color = Color(0xFF191919), fontWeight = FontWeight.Medium),
                                            cursorBrush = SolidColor(accentAmber),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Date selector on right (e.g. 03-Dec-26)
                    Box {
                        val formattedDate = remember(billDateOption, editingInvoice?.createdAtEpochMs) {
                            val date = if (billDateOption == "ORIGINAL" && editingInvoice != null) {
                                Date(editingInvoice.createdAtEpochMs)
                            } else {
                                val cal = Calendar.getInstance()
                                if (billDateOption == "YESTERDAY") cal.add(Calendar.DAY_OF_YEAR, -1)
                                cal.time
                            }
                            SimpleDateFormat("dd-MMM-yy", Locale.ENGLISH).format(date)
                        }
                        Text(
                            text = formattedDate,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF191919),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { isDateMenuOpen = true }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                        )
                        DropdownMenu(
                            expanded = isDateMenuOpen,
                            onDismissRequest = { isDateMenuOpen = false }
                        ) {
                            if (isEditing) {
                                DropdownMenuItem(
                                    text = { Text("Original Date") },
                                    onClick = { billDateOption = "ORIGINAL"; isDateMenuOpen = false }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Today") },
                                onClick = { billDateOption = "TODAY"; isDateMenuOpen = false }
                            )
                            DropdownMenuItem(
                                text = { Text("Yesterday") },
                                onClick = { billDateOption = "YESTERDAY"; isDateMenuOpen = false }
                            )
                        }
                    }
                }

                // Non-focus-stealing inline Customer Suggestions (keeps soft keyboard open while typing)
                if (isCustomerDropdownOpen && selectedCustomer == null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFFAF8F0),
                        border = androidx.compose.foundation.BorderStroke(1.dp, primaryYellow),
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                    ) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        hasUserChangedCustomerInEdit = true
                                        selectedCustomerId = null
                                        customerSearchQuery = ""
                                        isCustomerDropdownOpen = false
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.PersonOutline, contentDescription = null, modifier = Modifier.size(16.dp), tint = accentAmber)
                                    Text("Walk-in / Cash", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color(0xFF191919))
                                }
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Hide suggestions",
                                    tint = Color(0xFF777777),
                                    modifier = Modifier.size(16.dp).clickable { isCustomerDropdownOpen = false }
                                )
                            }
                            filteredCustomers.take(5).forEach { cust ->
                                HorizontalDivider(color = Color(0xFFEBE8E0))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            hasUserChangedCustomerInEdit = true
                                            selectedCustomerId = cust.id
                                            customerSearchQuery = ""
                                            isCustomerDropdownOpen = false
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(cust.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Color(0xFF191919))
                                    if (cust.phone.isNotBlank()) {
                                        Text(cust.phone, fontSize = 11.sp, color = Color(0xFF666666))
                                    }
                                }
                            }
                        }
                    }
                }

                if (errorMessage != null) {
                    Surface(
                        color = Color(0xFFFFEBEE),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(errorMessage!!, color = Color(0xFFB71C1C), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Icon(Icons.Default.Close, contentDescription = null, tint = Color(0xFFB71C1C), modifier = Modifier.size(14.dp).clickable { errorMessage = null })
                        }
                    }
                }

                // 3. Fast Inline Item Entry Row (matches reference image)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Item Description line
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "${lineItems.size + 1}.",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF191919)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    if (draftDescription.isEmpty()) {
                                        Text("Item Description", color = Color(0xFF9AA3B2), fontSize = 15.sp)
                                    }
                                    BasicTextField(
                                        value = draftDescription,
                                        onValueChange = {
                                            draftDescription = it
                                            draftProduct = null
                                            isProductDropdownOpen = it.isNotBlank()
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(fontSize = 15.sp, color = Color(0xFF191919), fontWeight = FontWeight.Medium),
                                        cursorBrush = SolidColor(accentAmber),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                HorizontalDivider(thickness = 1.5.dp, color = primaryYellow)
                            }
                            if (draftDescription.isNotBlank()) {
                                IconButton(
                                    onClick = {
                                        draftDescription = ""
                                        draftProduct = null
                                        draftRateText = ""
                                        isProductDropdownOpen = false
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.RemoveCircleOutline, contentDescription = "Clear item", tint = Color(0xFF6B778C), modifier = Modifier.size(20.dp))
                                }
                            } else {
                                IconButton(
                                    onClick = { isCatalogDialogOpen = true },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.Inventory2, contentDescription = "Browse Catalog", tint = accentAmber, modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        // Non-focus-stealing inline Product Suggestions (keeps soft keyboard open while typing)
                        if (isProductDropdownOpen && filteredProducts.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFFFAF8F0),
                                border = androidx.compose.foundation.BorderStroke(1.dp, primaryYellow),
                                shadowElevation = 2.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 24.dp, top = 4.dp)
                            ) {
                                Column {
                                    filteredProducts.take(5).forEachIndexed { idx, prod ->
                                        if (idx > 0) HorizontalDivider(color = Color(0xFFEBE8E0))
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    draftProduct = prod
                                                    draftDescription = prod.name
                                                    draftUnit = prod.unit.ifBlank { "pcs" }
                                                    draftRateText = if (prod.salePricePaise % 100L == 0L) (prod.salePricePaise / 100L).toString() else String.format(Locale.ENGLISH, "%.2f", prod.salePricePaise / 100.0)
                                                    if (draftQtyText.isBlank()) draftQtyText = "1"
                                                    isProductDropdownOpen = false
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(prod.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color(0xFF191919))
                                                val stockTxt = if (prod.stockQuantity % 1.0 == 0.0) prod.stockQuantity.toInt().toString() else "%.2f".format(Locale.ENGLISH, prod.stockQuantity)
                                                Text("Stock: $stockTxt ${prod.unit}", fontSize = 11.sp, color = Color(0xFF666666))
                                            }
                                            Text(
                                                "₹" + String.format(Locale.ENGLISH, "%.2f", prod.salePricePaise / 100.0),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                color = accentAmber
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Qty | Unit | Rate | + Add Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Qty
                        Column(modifier = Modifier.weight(0.85f)) {
                            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                if (draftQtyText.isEmpty()) {
                                    Text("Qty", color = Color(0xFF9AA3B2), fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                }
                                BasicTextField(
                                    value = draftQtyText,
                                    onValueChange = { if (it.isEmpty() || it.matches(Regex("""^\d*\.?\d*$"""))) draftQtyText = it },
                                    singleLine = true,
                                    textStyle = TextStyle(fontSize = 14.sp, color = Color(0xFF191919), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                    cursorBrush = SolidColor(accentAmber),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            HorizontalDivider(thickness = 1.dp, color = Color(0xFF8C96A5))
                        }

                        // Unit Dropdown
                        Box {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { isUnitMenuOpen = true }
                                    .padding(horizontal = 6.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = draftUnit.replaceFirstChar { it.uppercase() },
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF191919)
                                )
                                Icon(Icons.Default.ArrowDropDown, contentDescription = "Select Unit", tint = Color(0xFF42526E), modifier = Modifier.size(18.dp))
                            }
                            DropdownMenu(expanded = isUnitMenuOpen, onDismissRequest = { isUnitMenuOpen = false }) {
                                unitOptions.forEach { u ->
                                    DropdownMenuItem(
                                        text = { Text(u, fontWeight = if (u == draftUnit) FontWeight.Bold else FontWeight.Normal) },
                                        onClick = { draftUnit = u; isUnitMenuOpen = false }
                                    )
                                }
                            }
                        }

                        // Rate
                        Column(modifier = Modifier.weight(1.1f)) {
                            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                if (draftRateText.isEmpty()) {
                                    Text("Rate", color = Color(0xFF9AA3B2), fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                }
                                BasicTextField(
                                    value = draftRateText,
                                    onValueChange = { if (it.isEmpty() || it.matches(Regex("""^\d*\.?\d*$"""))) draftRateText = it },
                                    singleLine = true,
                                    textStyle = TextStyle(fontSize = 14.sp, color = Color(0xFF191919), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { addDraftItem() }),
                                    cursorBrush = SolidColor(accentAmber),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            HorizontalDivider(thickness = 1.dp, color = Color(0xFF8C96A5))
                        }

                        // + Add Button
                        Button(
                            onClick = { addDraftItem() },
                            colors = ButtonDefaults.buttonColors(containerColor = BillProTheme.colors.primaryYellow, contentColor = Color(0xFF191919)),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Add Item", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("Add", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // 4. Added Items Compact List (like: 1. Pencil  10 Pck  ₹80  ₹800.00)
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    if (lineItems.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Type item name above and tap + Add",
                                    color = Color(0xFF9AA3B2),
                                    fontSize = 13.sp
                                )
                            }
                        }
                    } else {
                        itemsIndexed(lineItems) { index, item ->
                            val qtyStr = if (item.quantity % 1.0 == 0.0) item.quantity.toInt().toString() else "%.2f".format(Locale.ENGLISH, item.quantity)
                            val rateStr = if (item.unitPricePaise % 100L == 0L) (item.unitPricePaise / 100L).toString() else String.format(Locale.ENGLISH, "%.2f", item.unitPricePaise / 100.0)
                            val totalStr = String.format(Locale.ENGLISH, "%.2f", item.lineTotalPaise / 100.0)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (index % 2 == 0) rowTint else Color.White)
                                    .clickable {
                                        // Tap row to load back into editor for quick modification
                                        draftProduct = item.product
                                        draftDescription = item.description
                                        draftQtyText = qtyStr
                                        draftUnit = item.unit
                                        draftRateText = rateStr
                                        lineItems.removeAt(index)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${index + 1}.",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF191919),
                                    modifier = Modifier.width(24.dp)
                                )
                                Text(
                                    text = item.description,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF191919),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 6.dp)
                                )
                                Text(
                                    text = "$qtyStr ${item.unit}",
                                    fontSize = 13.sp,
                                    color = Color(0xFF344563),
                                    modifier = Modifier.padding(end = 10.dp)
                                )
                                Text(
                                    text = "₹$rateStr",
                                    fontSize = 13.sp,
                                    color = Color(0xFF344563),
                                    modifier = Modifier.padding(end = 10.dp)
                                )
                                Text(
                                    text = "₹$totalStr",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF191919)
                                )
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Remove",
                                    tint = Color(0xFF9AA3B2),
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { lineItems.removeAt(index) }
                                )
                            }
                        }
                    }
                }

                // 5. Compact Summary Card + 6. Save / Share / Print Bar
                Surface(
                    color = summaryTint,
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Sub total
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Sub total", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF191919))
                            Text("₹" + String.format(Locale.ENGLISH, "%.2f", subtotalPaise / 100.0), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFF191919))
                        }

                        // Previous Balance (Compact inline toggle + manual input)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Prev. Balance", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color(0xFF344563))
                                if (customerPastBalancePaise > 0) {
                                    Text(
                                        "(Due: ₹" + String.format(Locale.ENGLISH, "%,.0f", customerPastBalancePaise / 100.0) + ")",
                                        fontSize = 10.sp,
                                        color = Color(0xFFD97706),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("₹", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF344563))
                                Column(modifier = Modifier.width(72.dp)) {
                                    BasicTextField(
                                        value = manualPreviousBalanceText,
                                        onValueChange = { input ->
                                            if (input.isEmpty() || input.matches(Regex("""^\d*\.?\d*$"""))) {
                                                manualPreviousBalanceText = input
                                                val num = input.toDoubleOrNull() ?: 0.0
                                                includePreviousBalance = num > 0
                                            }
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(fontSize = 13.sp, color = Color(0xFF191919), fontWeight = FontWeight.Bold, textAlign = TextAlign.End),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        cursorBrush = SolidColor(accentAmber),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    HorizontalDivider(thickness = 1.dp, color = Color(0xFF9AA3B2))
                                }
                                Checkbox(
                                    checked = includePreviousBalance,
                                    onCheckedChange = { checked ->
                                        includePreviousBalance = checked
                                        if (checked && (manualPreviousBalanceText.isBlank() || manualPreviousBalanceText == "0") && customerPastBalancePaise > 0) {
                                            manualPreviousBalanceText = if (customerPastBalancePaise % 100 == 0L) (customerPastBalancePaise / 100).toString() else String.format(Locale.ENGLISH, "%.2f", customerPastBalancePaise / 100.0)
                                        }
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = primaryYellow,
                                        checkmarkColor = Color(0xFF191919)
                                    ),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        // Discount (% and ₹)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Discount", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color(0xFF344563))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Column(modifier = Modifier.width(52.dp)) {
                                    BasicTextField(
                                        value = discountPercentText,
                                        onValueChange = { input ->
                                            if (input.isEmpty() || input.matches(Regex("""^\d*\.?\d*$"""))) {
                                                discountPercentText = input
                                                val pct = input.toDoubleOrNull() ?: 0.0
                                                val rupeeDisc = (subtotalPaise / 100.0) * (pct / 100.0)
                                                discountText = String.format(Locale.ENGLISH, "%.2f", rupeeDisc)
                                            }
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(fontSize = 13.sp, color = Color(0xFF6B778C), textAlign = TextAlign.End),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        cursorBrush = SolidColor(accentAmber),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    HorizontalDivider(thickness = 1.dp, color = Color(0xFF9AA3B2))
                                }
                                Text("%", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF191919))
                                Spacer(Modifier.width(4.dp))
                                Text("₹", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF191919))
                                Column(modifier = Modifier.width(68.dp)) {
                                    BasicTextField(
                                        value = discountText,
                                        onValueChange = { input ->
                                            if (input.isEmpty() || input.matches(Regex("""^\d*\.?\d*$"""))) {
                                                discountText = input
                                                val r = input.toDoubleOrNull() ?: 0.0
                                                val pct = if (subtotalPaise > 0) (r / (subtotalPaise / 100.0)) * 100.0 else 0.0
                                                discountPercentText = String.format(Locale.ENGLISH, "%.2f", pct)
                                            }
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(fontSize = 13.sp, color = Color(0xFF191919), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        cursorBrush = SolidColor(accentAmber),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    HorizontalDivider(thickness = 1.dp, color = Color(0xFF9AA3B2))
                                }
                            }
                        }

                        // Optional Notes toggle/input
                        if (isNoteEditorVisible) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Note", fontSize = 12.sp, color = Color(0xFF344563))
                                Column(modifier = Modifier.weight(1f)) {
                                    BasicTextField(
                                        value = notes,
                                        onValueChange = { notes = it },
                                        singleLine = true,
                                        textStyle = TextStyle(fontSize = 12.sp, color = Color(0xFF191919)),
                                        cursorBrush = SolidColor(accentAmber),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    HorizontalDivider(thickness = 1.dp, color = Color(0xFF9AA3B2))
                                }
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Hide note",
                                    tint = Color(0xFF6B778C),
                                    modifier = Modifier.size(14.dp).clickable { isNoteEditorVisible = false; notes = "" }
                                )
                            }
                        }

                        // Total + Cash / Credit Toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Total", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF191919))
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color.White
                                ) {
                                    Row(modifier = Modifier.padding(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        listOf("Cash", "UPI", "Credit").forEach { mode ->
                                            val selected = paymentMode == mode
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = if (selected) primaryYellow else Color.Transparent,
                                                modifier = Modifier.clickable {
                                                    paymentMode = mode
                                                    if (mode == "Credit") {
                                                        paidAmountText = "0.00"
                                                    } else {
                                                        paidAmountText = String.format(Locale.ENGLISH, "%.2f", totalAmountPaise / 100.0)
                                                    }
                                                }
                                            ) {
                                                Text(
                                                    text = mode,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (selected) Color(0xFF191919) else Color(0xFF777777),
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                if (!isNoteEditorVisible) {
                                    Text(
                                        text = "+ Note",
                                        fontSize = 11.sp,
                                        color = accentAmber,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clickable { isNoteEditorVisible = true }
                                    )
                                }
                            }

                            Text(
                                text = "₹" + String.format(Locale.ENGLISH, "%.2f", totalAmountPaise / 100.0),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF191919)
                            )
                        }

                        // Compact Paid Amount row when Credit or Partial payment
                        if (paymentMode == "Credit" || isEditing) {
                            val paidVal = ((paidAmountText.toDoubleOrNull() ?: 0.0) * 100).toLong().coerceIn(0, totalAmountPaise)
                            val remVal = (totalAmountPaise - paidVal).coerceAtLeast(0L)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Paid ₹", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF344563))
                                    Column(modifier = Modifier.width(80.dp)) {
                                        BasicTextField(
                                            value = paidAmountText,
                                            onValueChange = { if (it.isEmpty() || it.matches(Regex("""^\d*\.?\d*$"""))) paidAmountText = it },
                                            singleLine = true,
                                            textStyle = TextStyle(fontSize = 13.sp, color = Color(0xFF191919), fontWeight = FontWeight.Bold, textAlign = TextAlign.End),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            cursorBrush = SolidColor(accentAmber),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        HorizontalDivider(thickness = 1.dp, color = primaryYellow)
                                    }
                                }
                                Text(
                                    text = "Balance Due: ₹" + String.format(Locale.ENGLISH, "%.2f", remVal / 100.0),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (remVal > 0) Color(0xFFD97706) else Color(0xFF24A36A)
                                )
                            }
                        }

                        Spacer(Modifier.height(2.dp))

                        // 6. Save | Share | Print Pill Buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { saveInvoice(onInvoiceCreated) },
                                colors = ButtonDefaults.buttonColors(containerColor = primaryYellow, contentColor = Color(0xFF191919)),
                                shape = RoundedCornerShape(24.dp),
                                contentPadding = PaddingValues(vertical = 11.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(if (isEditing) "Update" else "Save", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }

                            Button(
                                onClick = { saveInvoice(onInvoiceCreatedAndShare) },
                                colors = ButtonDefaults.buttonColors(containerColor = primaryYellow, contentColor = Color(0xFF191919)),
                                shape = RoundedCornerShape(24.dp),
                                contentPadding = PaddingValues(vertical = 11.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Share", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }

                            Button(
                                onClick = { saveInvoice(onInvoiceCreatedAndPrint) },
                                colors = ButtonDefaults.buttonColors(containerColor = primaryYellow, contentColor = Color(0xFF191919)),
                                shape = RoundedCornerShape(24.dp),
                                contentPadding = PaddingValues(vertical = 11.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Print", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    // Optional Catalog Picker Dialog
    if (isCatalogDialogOpen) {
        AlertDialog(
            onDismissRequest = { isCatalogDialogOpen = false },
            title = { Text("Select Product", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (availableProducts.isEmpty()) {
                        item { Text("No products in inventory yet.", color = BillProTheme.colors.muted, fontSize = 13.sp) }
                    } else {
                        items(availableProducts) { prod ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFFF7F8FA),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        draftProduct = prod
                                        draftDescription = prod.name
                                        draftUnit = prod.unit.ifBlank { "pcs" }
                                        draftRateText = if (prod.salePricePaise % 100L == 0L) (prod.salePricePaise / 100L).toString() else String.format(Locale.ENGLISH, "%.2f", prod.salePricePaise / 100.0)
                                        if (draftQtyText.isBlank()) draftQtyText = "1"
                                        isCatalogDialogOpen = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(prod.name, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        val sTxt = if (prod.stockQuantity % 1.0 == 0.0) prod.stockQuantity.toInt().toString() else "%.2f".format(Locale.ENGLISH, prod.stockQuantity)
                                        Text("Stock: $sTxt ${prod.unit}", fontSize = 11.sp, color = Color(0xFF666666))
                                    }
                                    Text(
                                        "₹" + String.format(Locale.ENGLISH, "%.2f", prod.salePricePaise / 100.0),
                                        fontWeight = FontWeight.Bold,
                                        color = accentAmber
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { isCatalogDialogOpen = false }) { Text("Close") }
            },
            shape = RoundedCornerShape(16.dp)
        )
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
