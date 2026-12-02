package com.billpro.app.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.billpro.app.data.*
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

sealed class SyncStatus {
    object Idle : SyncStatus()
    object Syncing : SyncStatus()
    object Restoring : SyncStatus()
    data class Success(val message: String) : SyncStatus()
    data class Offline(val reason: String) : SyncStatus()
    data class Error(val error: String) : SyncStatus()
}

class BusinessSyncManager(
    private val context: Context,
    private val dao: BillProDao
) {
    companion object {
        private val syncMutex = Mutex()
        private val isRestoring = AtomicBoolean(false)
        private const val PREFS_NAME = "billpro_sync_prefs"
        private const val KEY_PENDING_PREFIX = "pending_sync_"
        private const val KEY_LAST_SYNC_PREFIX = "last_sync_"
        private const val KEY_FINGERPRINTS_PREFIX = "fingerprints_"
    }

    private fun sha256Short(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun loadFingerprints(businessId: String): MutableMap<String, String> {
        val raw = prefs.getString("$KEY_FINGERPRINTS_PREFIX$businessId", null) ?: return mutableMapOf()
        return try {
            val json = JSONObject(raw)
            val map = mutableMapOf<String, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = json.optString(k, "")
            }
            map
        } catch (_: Exception) {
            mutableMapOf()
        }
    }

    private fun saveFingerprints(businessId: String, map: Map<String, String>) {
        val json = JSONObject()
        for ((k, v) in map) {
            json.put(k, v)
        }
        prefs.edit().putString("$KEY_FINGERPRINTS_PREFIX$businessId", json.toString()).apply()
    }

    private fun storeFingerprint(s: StoreProfile): String =
        sha256Short("${s.storeName}|${s.phone}|${s.email}|${s.address}|${s.gstin}|${s.termsAndConditions}")

    private fun productFingerprint(p: ProductEntity): String =
        sha256Short("${p.name}|${p.sku}|${p.barcode}|${p.unit}|${p.salePricePaise}|${p.purchasePricePaise}|${p.gstRatePercent}|${p.stockQuantity}|${p.lowStockThreshold}|${p.updatedAtEpochMs}")

    private fun customerFingerprint(c: CustomerEntity): String =
        sha256Short("${c.name}|${c.phone}|${c.gstin}|${c.address}|${c.openingBalancePaise}|${c.updatedAtEpochMs}")

    private fun invoiceFingerprint(inv: InvoiceEntity, lines: List<InvoiceLineEntity>): String {
        val linesSig = lines.joinToString(";") {
            "${it.productId}:${it.description}:${it.quantity}:${it.unitPricePaise}:${it.unit}:${it.lineTotalPaise}"
        }
        return sha256Short("${inv.invoiceNumber}|${inv.customerId}|${inv.createdAtEpochMs}|${inv.subtotalPaise}|${inv.discountPaise}|${inv.previousBalancePaise}|${inv.totalPaise}|${inv.paidPaise}|${inv.status}|${inv.notes}|$linesSig")
    }

    private fun cashbookFingerprint(cb: CashbookEntryEntity): String =
        sha256Short("${cb.createdAtEpochMs}|${cb.direction}|${cb.category}|${cb.description}|${cb.amountPaise}|${cb.linkedInvoiceId}")

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun hasPendingLocalChanges(businessId: String): Boolean =
        prefs.getBoolean("$KEY_PENDING_PREFIX$businessId", false)

    fun markPendingLocalChanges(businessId: String) {
        prefs.edit().putBoolean("$KEY_PENDING_PREFIX$businessId", true).apply()
    }

    private fun clearPendingLocalChanges(businessId: String) {
        prefs.edit()
            .putBoolean("$KEY_PENDING_PREFIX$businessId", false)
            .putLong("$KEY_LAST_SYNC_PREFIX$businessId", System.currentTimeMillis())
            .apply()
    }

    fun getLastSyncedAtMs(businessId: String): Long =
        prefs.getLong("$KEY_LAST_SYNC_PREFIX$businessId", 0L)

    private fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private val isFirebaseAvailable: Boolean
        get() = try {
            FirebaseApp.getApps(context).isNotEmpty()
        } catch (_: Exception) {
            false
        }

    /**
     * Upload local business data (Store profile, products, customers, invoices with lines, and cashbook) to Firestore.
     * Uses incremental delta sync by default so only new or modified records consume Firestore writes.
     */
    suspend fun syncBusinessData(businessId: String, forceFullSync: Boolean = false): SyncStatus = withContext(Dispatchers.IO) {
        if (!isFirebaseAvailable) {
            return@withContext SyncStatus.Offline("Local storage active. Cloud synchronization requires Firebase to be configured.")
        }
        if (!isOnline()) {
            markPendingLocalChanges(businessId)
            return@withContext SyncStatus.Offline("No active internet connection. Changes saved locally on device.")
        }

        syncMutex.withLock {
            val fingerprints = loadFingerprints(businessId)
            var uploadedCount = 0
            try {
                val firestore = FirebaseFirestore.getInstance()
                val bizRef = firestore.collection("businesses").document(businessId)

                // 0. Sync Store Profile
                val store = StoreProfile.load(context, businessId)
                val storeFp = storeFingerprint(store)
                if (forceFullSync || fingerprints["store"] != storeFp) {
                    val storeDoc = hashMapOf(
                        "storeName" to store.storeName,
                        "phone" to store.phone,
                        "email" to store.email,
                        "address" to store.address,
                        "gstin" to store.gstin,
                        "termsAndConditions" to store.termsAndConditions,
                        "updatedAtEpochMs" to System.currentTimeMillis()
                    )
                    bizRef.set(storeDoc, SetOptions.merge()).await()
                    fingerprints["store"] = storeFp
                    uploadedCount++
                }

                // 1. Sync Products (only changed/new)
                val localProducts = dao.observeProducts(businessId).first()
                for (p in localProducts) {
                    val key = "prod_${p.id}"
                    val fp = productFingerprint(p)
                    if (!forceFullSync && fingerprints[key] == fp) continue
                    val doc = hashMapOf(
                        "id" to p.id,
                        "businessId" to businessId,
                        "name" to p.name,
                        "sku" to p.sku,
                        "barcode" to p.barcode,
                        "unit" to p.unit,
                        "salePricePaise" to p.salePricePaise,
                        "purchasePricePaise" to p.purchasePricePaise,
                        "gstRatePercent" to p.gstRatePercent,
                        "stockQuantity" to p.stockQuantity,
                        "lowStockThreshold" to p.lowStockThreshold,
                        "updatedAtEpochMs" to p.updatedAtEpochMs
                    )
                    bizRef.collection("products").document(key).set(doc, SetOptions.merge()).await()
                    fingerprints[key] = fp
                    uploadedCount++
                }

                // 2. Sync Customers (only changed/new)
                val localCustomers = dao.observeCustomers(businessId).first()
                for (c in localCustomers) {
                    val key = "cust_${c.id}"
                    val fp = customerFingerprint(c)
                    if (!forceFullSync && fingerprints[key] == fp) continue
                    val doc = hashMapOf(
                        "id" to c.id,
                        "businessId" to businessId,
                        "name" to c.name,
                        "phone" to c.phone,
                        "gstin" to c.gstin,
                        "address" to c.address,
                        "openingBalancePaise" to c.openingBalancePaise,
                        "updatedAtEpochMs" to c.updatedAtEpochMs
                    )
                    bizRef.collection("customers").document(key).set(doc, SetOptions.merge()).await()
                    fingerprints[key] = fp
                    uploadedCount++
                }

                // 3. Sync Invoices (only changed/new, including line items and previous balance)
                val localInvoices = dao.observeInvoices(businessId).first()
                for (inv in localInvoices) {
                    val lines = dao.getInvoiceLines(inv.id, businessId)
                    val key = "inv_${inv.id}"
                    val fp = invoiceFingerprint(inv, lines)
                    if (!forceFullSync && fingerprints[key] == fp) continue
                    val linesList = lines.map { l ->
                        hashMapOf(
                            "id" to l.id,
                            "productId" to (l.productId ?: 0L),
                            "description" to l.description,
                            "quantity" to l.quantity,
                            "unitPricePaise" to l.unitPricePaise,
                            "unit" to l.unit,
                            "gstRatePercent" to l.gstRatePercent,
                            "taxableValuePaise" to l.taxableValuePaise,
                            "taxPaise" to l.taxPaise,
                            "lineTotalPaise" to l.lineTotalPaise
                        )
                    }

                    val doc = hashMapOf(
                        "id" to inv.id,
                        "businessId" to businessId,
                        "invoiceNumber" to inv.invoiceNumber,
                        "customerId" to (inv.customerId ?: 0L),
                        "createdAtEpochMs" to inv.createdAtEpochMs,
                        "placeOfSupplyStateCode" to inv.placeOfSupplyStateCode,
                        "isInterState" to inv.isInterState,
                        "subtotalPaise" to inv.subtotalPaise,
                        "cgstPaise" to inv.cgstPaise,
                        "sgstPaise" to inv.sgstPaise,
                        "igstPaise" to inv.igstPaise,
                        "discountPaise" to inv.discountPaise,
                        "previousBalancePaise" to inv.previousBalancePaise,
                        "totalPaise" to inv.totalPaise,
                        "paidPaise" to inv.paidPaise,
                        "status" to inv.status,
                        "notes" to inv.notes,
                        "lines" to linesList
                    )
                    bizRef.collection("invoices").document(key).set(doc, SetOptions.merge()).await()
                    fingerprints[key] = fp
                    uploadedCount++
                }

                // 4. Sync Cashbook Entries (only changed/new)
                val localCashbook = dao.observeCashbook(businessId).first()
                for (cb in localCashbook) {
                    val key = "cb_${cb.id}"
                    val fp = cashbookFingerprint(cb)
                    if (!forceFullSync && fingerprints[key] == fp) continue
                    val doc = hashMapOf(
                        "id" to cb.id,
                        "businessId" to businessId,
                        "createdAtEpochMs" to cb.createdAtEpochMs,
                        "direction" to cb.direction,
                        "category" to cb.category,
                        "description" to cb.description,
                        "amountPaise" to cb.amountPaise,
                        "linkedInvoiceId" to (cb.linkedInvoiceId ?: 0L)
                    )
                    bizRef.collection("cashbook").document(key).set(doc, SetOptions.merge()).await()
                    fingerprints[key] = fp
                    uploadedCount++
                }

                clearPendingLocalChanges(businessId)
                val msg = when {
                    forceFullSync -> "Backed up ${localProducts.size} products, ${localCustomers.size} customers, ${localInvoices.size} invoices to Cloud Firestore."
                    uploadedCount == 0 -> "Already up to date with Cloud Firestore."
                    else -> "Synced $uploadedCount changed item(s) to Cloud Firestore."
                }
                SyncStatus.Success(msg)
            } catch (e: Exception) {
                SyncStatus.Error(e.localizedMessage ?: "Sync error occurred.")
            } finally {
                saveFingerprints(businessId, fingerprints)
            }
        }
    }

    /**
     * Download and restore business data from Cloud Firestore into the local Room SQLite database.
     * Perfect for setting up or logging in from a second device.
     */
    suspend fun restoreBusinessDataFromCloud(businessId: String): SyncStatus = withContext(Dispatchers.IO) {
        if (!isFirebaseAvailable) {
            return@withContext SyncStatus.Offline("Cloud synchronization requires Firebase to be configured.")
        }
        if (!isOnline()) {
            return@withContext SyncStatus.Offline("No active internet connection to restore from cloud.")
        }

        syncMutex.withLock {
            isRestoring.set(true)
            val fingerprints = loadFingerprints(businessId)
            try {
            val firestore = FirebaseFirestore.getInstance()
            val bizRef = firestore.collection("businesses").document(businessId)

            // 0. Restore Store Profile
            val storeSnapshot = bizRef.get().await()
            if (storeSnapshot != null && storeSnapshot.exists()) {
                val storeName = storeSnapshot.getString("storeName") ?: ""
                val phone = storeSnapshot.getString("phone") ?: ""
                val email = storeSnapshot.getString("email") ?: ""
                val address = storeSnapshot.getString("address") ?: ""
                val gstin = storeSnapshot.getString("gstin") ?: ""
                val terms = storeSnapshot.getString("termsAndConditions") ?: ""
                if (storeName.isNotBlank()) {
                    val profile = StoreProfile(
                        storeName = storeName,
                        phone = phone,
                        email = email,
                        address = address,
                        gstin = gstin,
                        termsAndConditions = terms
                    )
                    StoreProfile.save(context, profile, businessId)
                    fingerprints["store"] = storeFingerprint(profile)
                }
            }

            // 1. Restore Products
            val prodSnapshots = bizRef.collection("products").get().await()
            var restoredProductsCount = 0
            for (doc in prodSnapshots.documents) {
                val id = doc.getLong("id") ?: 0L
                val name = doc.getString("name") ?: ""
                if (name.isBlank()) continue
                val sku = doc.getString("sku") ?: ""
                val barcode = doc.getString("barcode") ?: ""
                val unit = doc.getString("unit") ?: "pcs"
                val salePrice = doc.getLong("salePricePaise") ?: 0L
                val purchasePrice = doc.getLong("purchasePricePaise") ?: 0L
                val gst = doc.getDouble("gstRatePercent") ?: 0.0
                val stock = doc.getDouble("stockQuantity") ?: 0.0
                val lowThreshold = doc.getDouble("lowStockThreshold") ?: 5.0
                val updated = doc.getLong("updatedAtEpochMs") ?: System.currentTimeMillis()
                val existing = if (id > 0L) dao.getProductById(id, businessId) else null
                if (existing != null && existing.updatedAtEpochMs > updated) {
                    continue
                }

                val prod = ProductEntity(
                    id = id,
                    businessId = businessId,
                    name = name,
                    sku = sku,
                    barcode = barcode,
                    unit = unit,
                    salePricePaise = salePrice,
                    purchasePricePaise = purchasePrice,
                    gstRatePercent = gst,
                    stockQuantity = stock,
                    lowStockThreshold = lowThreshold,
                    updatedAtEpochMs = updated
                )
                dao.upsertProduct(prod)
                fingerprints["prod_${prod.id}"] = productFingerprint(prod)
                restoredProductsCount++
            }

            // 2. Restore Customers
            val custSnapshots = bizRef.collection("customers").get().await()
            var restoredCustomersCount = 0
            for (doc in custSnapshots.documents) {
                val id = doc.getLong("id") ?: 0L
                val name = doc.getString("name") ?: ""
                if (name.isBlank()) continue
                val phone = doc.getString("phone") ?: ""
                val gstin = doc.getString("gstin") ?: ""
                val address = doc.getString("address") ?: ""
                val opening = doc.getLong("openingBalancePaise") ?: 0L
                val updated = doc.getLong("updatedAtEpochMs") ?: System.currentTimeMillis()
                val existingCust = if (id > 0L) dao.getCustomerById(id, businessId) else null
                if (existingCust != null && existingCust.updatedAtEpochMs > updated) {
                    continue
                }

                val cust = CustomerEntity(
                    id = id,
                    businessId = businessId,
                    name = name,
                    phone = phone,
                    gstin = gstin,
                    address = address,
                    openingBalancePaise = opening,
                    updatedAtEpochMs = updated
                )
                dao.upsertCustomer(cust)
                fingerprints["cust_${cust.id}"] = customerFingerprint(cust)
                restoredCustomersCount++
            }

            // 3. Restore Invoices with line items
            val invSnapshots = bizRef.collection("invoices").get().await()
            var restoredInvoicesCount = 0
            for (doc in invSnapshots.documents) {
                val id = doc.getLong("id") ?: 0L
                val invNum = doc.getString("invoiceNumber") ?: "INV-${id}"
                val custId = doc.getLong("customerId")?.takeIf { it > 0 }
                val created = doc.getLong("createdAtEpochMs") ?: System.currentTimeMillis()
                val posState = doc.getString("placeOfSupplyStateCode") ?: ""
                val isInter = doc.getBoolean("isInterState") ?: false
                val subtotal = doc.getLong("subtotalPaise") ?: 0L
                val cgst = doc.getLong("cgstPaise") ?: 0L
                val sgst = doc.getLong("sgstPaise") ?: 0L
                val igst = doc.getLong("igstPaise") ?: 0L
                val discount = doc.getLong("discountPaise") ?: 0L
                val previousBalance = doc.getLong("previousBalancePaise") ?: 0L
                val total = doc.getLong("totalPaise") ?: 0L
                val paid = doc.getLong("paidPaise") ?: 0L
                val status = doc.getString("status") ?: "PAID"
                val notes = doc.getString("notes") ?: ""

                val existingInv = if (id > 0L) dao.getInvoiceById(id, businessId) else null
                val targetId = if (existingInv != null && existingInv.invoiceNumber != invNum) {
                    0L // Prevent overwriting a different local bill when IDs collide across devices
                } else {
                    id
                }

                val invoice = InvoiceEntity(
                    id = targetId,
                    businessId = businessId,
                    invoiceNumber = invNum,
                    customerId = custId,
                    createdAtEpochMs = created,
                    placeOfSupplyStateCode = posState,
                    isInterState = isInter,
                    subtotalPaise = subtotal,
                    cgstPaise = cgst,
                    sgstPaise = sgst,
                    igstPaise = igst,
                    discountPaise = discount,
                    previousBalancePaise = previousBalance,
                    totalPaise = total,
                    paidPaise = paid,
                    status = status,
                    notes = notes
                )
                val savedInvoiceId = dao.upsertInvoice(invoice)
                val finalInvoiceId = if (targetId == 0L) savedInvoiceId else id

                // Restore line items
                val rawLines = doc.get("lines") as? List<*>
                if (rawLines != null) {
                    val dbLines = rawLines.mapNotNull { item ->
                        val m = item as? Map<*, *> ?: return@mapNotNull null
                        val lineId = if (targetId == 0L) 0L else ((m["id"] as? Number)?.toLong() ?: 0L)
                        val prodId = (m["productId"] as? Number)?.toLong()?.takeIf { it > 0 }
                        val desc = (m["description"] as? String) ?: "Item"
                        val qty = (m["quantity"] as? Number)?.toDouble() ?: 1.0
                        val unitPrice = (m["unitPricePaise"] as? Number)?.toLong() ?: 0L
                        val unit = (m["unit"] as? String)?.ifBlank { "pcs" } ?: "pcs"
                        val gst = (m["gstRatePercent"] as? Number)?.toDouble() ?: 0.0
                        val taxable = (m["taxableValuePaise"] as? Number)?.toLong() ?: (qty * unitPrice).toLong()
                        val tax = (m["taxPaise"] as? Number)?.toLong() ?: 0L
                        val lineTotal = (m["lineTotalPaise"] as? Number)?.toLong() ?: (qty * unitPrice).toLong()
                        InvoiceLineEntity(
                            id = lineId,
                            businessId = businessId,
                            invoiceId = finalInvoiceId,
                            productId = prodId,
                            description = desc,
                            quantity = qty,
                            unitPricePaise = unitPrice,
                            unit = unit,
                            gstRatePercent = gst,
                            taxableValuePaise = taxable,
                            taxPaise = tax,
                            lineTotalPaise = lineTotal
                        )
                    }
                    if (dbLines.isNotEmpty()) {
                        dao.deleteInvoiceLines(finalInvoiceId, businessId)
                        dao.insertInvoiceLines(dbLines)
                    }
                    fingerprints["inv_${finalInvoiceId}"] = invoiceFingerprint(invoice.copy(id = finalInvoiceId), dbLines)
                } else {
                    fingerprints["inv_${finalInvoiceId}"] = invoiceFingerprint(invoice.copy(id = finalInvoiceId), emptyList())
                }
                restoredInvoicesCount++
            }

            // 4. Restore Cashbook Entries
            val cbSnapshots = bizRef.collection("cashbook").get().await()
            for (doc in cbSnapshots.documents) {
                val id = doc.getLong("id") ?: 0L
                val created = doc.getLong("createdAtEpochMs") ?: System.currentTimeMillis()
                val direction = doc.getString("direction") ?: "IN"
                val category = doc.getString("category") ?: "SALES"
                val desc = doc.getString("description") ?: ""
                val amount = doc.getLong("amountPaise") ?: 0L
                val linkedInv = doc.getLong("linkedInvoiceId")?.takeIf { it > 0 }

                val entry = CashbookEntryEntity(
                    id = id,
                    businessId = businessId,
                    createdAtEpochMs = created,
                    direction = direction,
                    category = category,
                    description = desc,
                    amountPaise = amount,
                    linkedInvoiceId = linkedInv
                )
                dao.insertCashbookEntry(entry)
                fingerprints["cb_${entry.id}"] = cashbookFingerprint(entry)
            }

            prefs.edit().putLong("$KEY_LAST_SYNC_PREFIX$businessId", System.currentTimeMillis()).apply()
            SyncStatus.Success("Restored $restoredProductsCount products, $restoredCustomersCount customers, and $restoredInvoicesCount invoices from Cloud Firestore.")
            } catch (e: Exception) {
                SyncStatus.Error(e.localizedMessage ?: "Failed to restore data from Cloud Firestore.")
            } finally {
                saveFingerprints(businessId, fingerprints)
                isRestoring.set(false)
            }
        }
    }

    /**
     * Safe auto-sync on app launch or resume:
     * - Only restores from cloud automatically when the local database is completely empty (e.g., new device).
     * - When local data already exists, pushes local changes to Firestore without overwriting local bills.
     */
    suspend fun autoSyncOnStartupOrResume(businessId: String): SyncStatus {
        if (!isFirebaseAvailable || !isOnline()) {
            return SyncStatus.Offline("Offline - using local storage")
        }
        val localInvoices = dao.observeInvoices(businessId).first()
        val localProducts = dao.observeProducts(businessId).first()
        return if (localInvoices.isEmpty() && localProducts.isEmpty() && !hasPendingLocalChanges(businessId)) {
            restoreBusinessDataFromCloud(businessId)
        } else {
            syncBusinessData(businessId)
        }
    }

    /**
     * Observe local Room tables for this business and automatically push changes to Firestore
     * after a short debounce window (2.5s), ignoring emissions caused by cloud restore.
     */
    fun observeAndAutoSync(scope: CoroutineScope, businessId: String): Job {
        return scope.launch(Dispatchers.IO) {
            combine(
                dao.observeProducts(businessId),
                dao.observeCustomers(businessId),
                dao.observeInvoices(businessId),
                dao.observeCashbook(businessId)
            ) { _, _, _, _ -> Unit }
                .drop(1) // Skip initial Room subscription emission
                .collectLatest {
                    if (isRestoring.get()) return@collectLatest
                    markPendingLocalChanges(businessId)
                    delay(2500L)
                    if (!isRestoring.get() && isFirebaseAvailable && isOnline()) {
                        syncBusinessData(businessId)
                    }
                }
        }
    }

    /**
     * Register a network callback so any pending local changes created offline are automatically
     * pushed to Firestore as soon as internet connectivity returns.
     * Returns an unregister lambda.
     */
    fun registerNetworkAutoSync(scope: CoroutineScope, businessId: String): () -> Unit {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return {}
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch(Dispatchers.IO) {
                    delay(1000L)
                    if (hasPendingLocalChanges(businessId)) {
                        syncBusinessData(businessId)
                    } else {
                        autoSyncOnStartupOrResume(businessId)
                    }
                }
            }
        }
        return try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, callback)
            val unregister: () -> Unit = {
                try {
                    cm.unregisterNetworkCallback(callback)
                } catch (_: Exception) {}
            }
            unregister
        } catch (_: Exception) {
            {}
        }
    }
}
