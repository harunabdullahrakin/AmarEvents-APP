package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CompanionRepository
import com.example.data.api.TicketOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class OrderStatusTab(
    val label: String,
    val apiStatus: String,
    val tag: String,
) {
    PENDING("Pending", "Pending", "orders_tab_pending"),
    APPROVED("Approved", "Success", "orders_tab_approved"),
    FAILED("Failed", "Failed", "orders_tab_failed"),
}

data class OrdersUiState(
    val selectedTab: OrderStatusTab = OrderStatusTab.PENDING,
    val pendingCount: Int = 0,
    val approvedCount: Int = 0,
    val failedCount: Int = 0,
    val tickets: List<TicketOrder> = emptyList(),
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val reviewingTicketId: Long? = null,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null,
) {
    val filteredTickets: List<TicketOrder>
        get() {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) return tickets
            return tickets.filter { order ->
                order.eventName.lowercase().contains(q) ||
                    order.name.lowercase().contains(q) ||
                    order.email.lowercase().contains(q) ||
                    order.phone.lowercase().contains(q) ||
                    order.ticketType.lowercase().contains(q) ||
                    order.method.lowercase().contains(q) ||
                    order.trxId.lowercase().contains(q) ||
                    order.senderNumber.lowercase().contains(q) ||
                    order.id.toString().contains(q)
            }
        }
}

class OrdersViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = CompanionRepository(application.applicationContext)

    private val _uiState = MutableStateFlow(OrdersUiState())
    val uiState: StateFlow<OrdersUiState> = _uiState.asStateFlow()

    private var hasLoadedOnce = false

    fun ensureLoaded() {
        if (!hasLoadedOnce) {
            hasLoadedOnce = true
            loadOrders(isRefresh = false)
        }
    }

    fun selectTab(tab: OrderStatusTab) {
        if (_uiState.value.selectedTab == tab && hasLoadedOnce) return
        _uiState.update { it.copy(selectedTab = tab, errorMessage = null) }
        loadOrders(isRefresh = false)
    }

    fun openPendingOrders() {
        _uiState.update { it.copy(selectedTab = OrderStatusTab.PENDING, errorMessage = null) }
        hasLoadedOnce = true
        loadOrders(isRefresh = true)
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun refreshOrders() {
        hasLoadedOnce = true
        loadOrders(isRefresh = true)
    }

    fun loadOrders(isRefresh: Boolean) {
        val current = _uiState.value
        if (current.isLoading || current.isRefreshing) return
        val targetTab = current.selectedTab

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = !isRefresh,
                    isRefreshing = isRefresh,
                    errorMessage = null,
                )
            }

            val result = repository.fetchTickets(
                status = targetTab.apiStatus,
                limit = 100,
                offset = 0,
            )

            if (result.success) {
                _uiState.update {
                    it.copy(
                        pendingCount = result.pendingCount,
                        approvedCount = result.approvedCount,
                        failedCount = result.failedCount,
                        tickets = result.tickets,
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = null,
                    )
                }
            } else {
                val err = result.message.ifBlank { result.title.ifBlank { "Unable to load ticket orders." } }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = err,
                        snackbarMessage = if (isRefresh) err else it.snackbarMessage,
                    )
                }
            }
        }
    }

    fun reviewOrder(ticketId: Long, approve: Boolean) {
        if (_uiState.value.reviewingTicketId != null) return
        val decision = if (approve) "approve" else "deny"

        viewModelScope.launch {
            _uiState.update { it.copy(reviewingTicketId = ticketId) }
            val result = repository.reviewTicket(ticketId = ticketId, decision = decision)
            if (result.success) {
                val feedback = result.message.ifBlank {
                    if (approve) "Order #$ticketId approved." else "Order #$ticketId denied."
                }
                _uiState.update {
                    it.copy(
                        reviewingTicketId = null,
                        snackbarMessage = feedback,
                    )
                }
                // Immediately reload orders and counts from server.
                loadOrders(isRefresh = true)
            } else {
                val err = result.message.ifBlank { result.title.ifBlank { "Unable to update order status." } }
                _uiState.update {
                    it.copy(
                        reviewingTicketId = null,
                        snackbarMessage = err,
                    )
                }
            }
        }
    }

    fun resetOnUnpair() {
        hasLoadedOnce = false
        _uiState.value = OrdersUiState()
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }
}
