package com.stoxsim.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.stoxsim.app.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.Instant
import java.math.RoundingMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.IOException
import java.math.BigDecimal
import java.util.UUID

internal data class EmailLinkPrompt(val action: EmailAction, val id: String = UUID.randomUUID().toString())

internal data class AppState(
    val derivatives: DerivativesState = DerivativesState(),
    val restoring: Boolean = true, val restoreFailed: Boolean = false,
    val working: Boolean = false, val user: User? = null, val referralCode: String? = null,
    val region: String = "INDIA", val accountId: String = "", val screen: String = "Home",
    val dark: Boolean = false, val streamStatus: String = "OFFLINE", val portfolio: Portfolio? = null,
    val instruments: List<Instrument> = emptyList(), val searched: Boolean = false,
    val searchLoading: Boolean = false, val searchError: String? = null,
    val selected: Instrument? = null, val quote: Quote? = null, val candles: List<Candle> = emptyList(),
    val chartMonths: Long = 1, val insightPeriod: String = "quarterly",
    val data: Map<String, JSONObject> = emptyMap(), val lists: Map<String, List<JSONObject>> = emptyMap(),
    val sectionErrors: Map<String, String> = emptyMap(), val export: String? = null,
    val searchQuery: String = "", val recentStocks: List<Instrument> = emptyList(),
    val chats: List<FinwizConversation> = emptyList(), val activeChatId: String? = null,
    val finwizWaiting: Boolean = false,
    val learningModule: String = "LEARN", val readModules: Set<String> = emptySet(),
    val billing: PlayBillingState = PlayBillingState(),
    val error: String? = null, val notice: String? = null
) {
    val account: Account? get() = user?.accounts?.find { it.id == accountId }
    val activeChat: FinwizConversation? get() = chats.find { it.id == activeChatId }
    val currency: String get() = account?.currency ?: if (region == "INDIA") "INR" else "USD"
}

internal class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val api = (application as StoxSimApplication).api
    private val stockSearch = StockSearch(viewModelScope, api::search)
    private fun cancelSearch() { stockSearch.cancel(); mutable.update { it.copy(searchLoading = false) } }
    private val preferences = application.getSharedPreferences("appearance", 0)
    private val mutable = MutableStateFlow(AppState(dark = preferences.getBoolean("last-dark", false)))
    val state = mutable.asStateFlow()
    // Retain a write's key after an ambiguous network failure. Explicit retries reuse it.
    private var pendingOrder: Pair<OrderDraft, String>? = null
    private var pendingScenario: Pair<String, String>? = null
    private var pendingSandbox: String? = null
    private var playBilling: PlayBilling? = null
    private val billingVerifications = mutableSetOf<Job>()
    private fun closeBilling() { playBilling?.close(); playBilling = null; billingVerifications.toList().forEach { it.cancel() }; billingVerifications.clear() }
    private var pagePending = false
    private var journeyJob: Job? = null
    private var finwizJob: Job? = null
    private var foreground = false
    private var streamJob: Job? = null
    private var streakJob: Job? = null
    private var streakTracker = DailyStreakTracker()
    private var activityTracker = ProductActivityTracker()
    private var activityJob: Job? = null
    private var pendingEmailLink: EmailActionLink? = null
    private val emailAction = MutableStateFlow<EmailLinkPrompt?>(null)
    val emailLinkAction = emailAction.asStateFlow()

    fun receiveReferralLink(raw: String?) {
        if (mutable.value.user != null) return
        val code = ReferralLink.parse(raw)
        mutable.update {
            if (code == null) it.copy(error = "This referral link is invalid.")
            else it.copy(referralCode = code, error = null, notice = null)
        }
    }

    fun receiveEmailLink(raw: String?) {
        val link = EmailActionLink.parse(raw)
        if (link == null) {
            pendingEmailLink = null; emailAction.value = null
            mutable.update { it.copy(error = "This StoxSim email link is invalid. Request a new link and check Inbox and Spam/Junk.") }
            return
        }
        pendingEmailLink = link
        emailAction.value = EmailLinkPrompt(link.action)
        clearMessage()
    }
    fun dismissEmailLink() { pendingEmailLink = null; emailAction.value = null; clearMessage() }
    fun emailBrowserUrl(): String? = pendingEmailLink?.browserUrl()
    fun completeEmailLink(password: String? = null) = runAction {
        val link = pendingEmailLink ?: return@runAction
        try { api.completeEmailLink(link, password) }
        catch (failure: ApiFailure) {
            mutable.update { it.copy(error = if (failure.status == 401) "This email link is invalid, expired or already used. Request a new link and check Inbox and Spam/Junk." else failure.message) }
            return@runAction
        }
        if (pendingEmailLink === link) { pendingEmailLink = null; emailAction.value = null }
        if (link.action == EmailAction.RESET_PASSWORD) {
            cancelSearch()
            mutable.value = AppState(restoring = false, working = true, notice = "Password reset. All existing sessions have been signed out. Sign in with your new password.")
        } else {
            if (mutable.value.user != null) {
                try { val user = api.currentUser(); mutable.update { it.copy(user = user) } }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* Verification succeeded; profile can refresh independently. */ }
            }
            mutable.update { it.copy(notice = "Email verified. You can continue in StoxSim.") }
        }
    }

    private fun startProductActivity() {
        if (!foreground || mutable.value.user == null || activityJob?.isActive == true) return
        val tracker = activityTracker
        val userId = mutable.value.user!!.id
        activityJob = viewModelScope.launch {
            while (isActive && foreground && mutable.value.user?.id == userId && tracker === activityTracker) {
                if (!mutable.value.working && emailAction.value == null) {
                    val events = if (mutable.value.hasLoadedStockResearch())
                        listOf(ProductActivity.ACTIVE, ProductActivity.STOCK_OPENED) else listOf(ProductActivity.ACTIVE)
                    for (event in events) {
                        if (!foreground || mutable.value.user?.id != userId || tracker !== activityTracker) break
                        val day = tracker.attempt(event, Instant.now()) ?: continue
                        if (api.recordActivity(userId, event) && tracker === activityTracker) tracker.confirmed(event, day)
                    }
                }
                delay(60_000)
            }
        }
    }
    private fun restartProductActivity() { activityJob?.cancel(); activityJob = null; startProductActivity() }


    init {
        restore()
        viewModelScope.launch { PushNotifications.tokenChanges.collect { syncPush() } }
        viewModelScope.launch { state.collect { if(it.user == null && !it.restoring) PushNotifications.clear(getApplication()) } }
    }
    private var pendingPushOwner: String? = null
    fun receivePush(owner: String?) {
        pendingPushOwner = owner
        if(owner != null && mutable.value.user?.id == owner) { pendingPushOwner = null; openScreen("Notifications") }
    }
    private fun syncPush() {
        val owner=mutable.value.user?.id ?: return
        viewModelScope.launch {
            try { PushNotifications.sync(getApplication(),api,owner) }
            catch(cancelled: CancellationException){throw cancelled}
            catch(_: Exception){ /* Optional delivery cannot block account actions. */ }
        }
    }

    fun restore() = runAction {
        mutable.update { it.copy(restoring = true, restoreFailed = false) }
        try {
            val user = api.restore()
            mutable.update { it.copy(restoring = false) }
            if (user != null) signedIn(user)
        } catch (_: SessionExpired) {
            mutable.update { it.copy(user = null, restoring = false) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            mutable.update { it.copy(restoring = false, restoreFailed = true,
                error = "Cannot reconnect to StoxSim. Check your connection and retry.") }
        }
    }

    fun authenticate(email: String, password: String, name: String?) = runAction {
        signedIn(api.authenticate(email, password, name, mutable.value.referralCode))
        if (name != null) mutable.update { it.copy(notice = "Account created. Verify your email address. " + EMAIL_GUIDANCE) }
    }
    fun googleAuthenticate(context: android.content.Context, name: String?, accepted: Boolean) = runAction {
        if (name != null && (!accepted || name.trim().length !in 2..100)) {
            throw GoogleSignInFailure("Enter a display name and accept the Terms and Privacy Notice.")
        }
        val referralCode = mutable.value.referralCode
        val challenge = api.googleChallenge()
        val credential = GoogleCredentials.request(context, challenge)
        signedIn(api.googleAuthenticate(credential, challenge.binding, name, accepted, referralCode))
    }
    fun googleAccountAction(context: android.content.Context, newPassword: String?, confirmed: Boolean) = runAction {
        if (newPassword == null && !confirmed) throw GoogleSignInFailure("Confirm permanent account deletion first.")
        val challenge = api.googleChallenge()
        val credential = GoogleCredentials.request(context, challenge)
        val body = JSONObject().put("credential", credential).put("binding", challenge.binding)
        if (newPassword != null) body.put("newPassword", newPassword) else body.put("confirmed", confirmed)
        api.mutate("auth/google/native/" + if (newPassword == null) "delete" else "password", body = body)
        api.endLocalSession()
        GoogleCredentials.clear(getApplication())
        cancelSearch()
        mutable.value = AppState(restoring = false, working = true, notice = if (newPassword == null) "Your account has been deleted."
            else "Password added. All sessions signed out. Sign in with Google or your new password.")
    }
    private suspend fun signedIn(user: User) {
        if(PushNotifications.owner(getApplication()) != user.id) PushNotifications.clear(getApplication())
        closeBilling()
        cancelSearch()
        streakJob?.cancel(); streakJob = null
        streakTracker = DailyStreakTracker()
        activityJob?.cancel(); activityJob = null; activityTracker = ProductActivityTracker()
        pendingOrder = null; pendingScenario = null; pendingSandbox = null
        val first = user.accounts.firstOrNull { it.region == "INDIA" && it.kind == "STANDARD" }
            ?: user.accounts.firstOrNull()
        mutable.value = AppState(restoring = false, working = true, user = user,
            region = first?.region ?: "INDIA", accountId = first?.id.orEmpty(),
            dark = preferences.getBoolean(user.email, false),
            readModules = preferences.getStringSet("lessons:${user.email}", emptySet())?.toSet().orEmpty())
        preferences.edit().putBoolean("last-dark", mutable.value.dark).apply()
        readAccounts()
        loadPage()
        startStream()
        syncPush()
        if(pendingPushOwner == user.id) { pendingPushOwner = null; openScreen("Notifications") }
    }
    fun forgot(email: String) = runAction {
        api.forgotPassword(email)
        mutable.update { it.copy(notice = "If an account exists for this email, a reset link has been sent. " + EMAIL_GUIDANCE + " Open the link to finish resetting your password.") }
    }
    fun setDark(dark: Boolean) {
        mutable.value.user?.email?.let { preferences.edit().putBoolean(it, dark).apply() }
        preferences.edit().putBoolean("last-dark", dark).apply()
        mutable.update { it.copy(dark = dark) }
    }
    fun openScreen(screen: String) {
        if (screen !in listOf("Home", "Learn", "Learner profile", "Notifications", "Reflections", "Markets", "F&O", "Stock", "Watchlist", "Portfolio", "Orders", "Explore", "Scenario Lab",
                "Learning path", "Competitions", "Campus", "Finwiz", "Finwiz lesson", "Finwiz chat", "Account", "Profile & security", "Subscriptions", "Wallet", "Rewards", "Weekly reports", "Portfolio analysis")) return
        cancelSearch()
        mutable.update { it.copy(screen = screen, error = null, notice = null) }
        if (mutable.value.working) pagePending = true else refresh()
    }
    fun foreground(active: Boolean) {
        foreground = active
        if (!active) { journeyJob?.cancel(); journeyJob = null; cancelSearch(); activityJob?.cancel(); activityJob = null; streakJob?.cancel(); streakJob = null; streamJob?.cancel(); streamJob = null; mutable.update { it.copy(streamStatus = "OFFLINE") } }
        else {
            startStream(); startDailyStreak(); startProductActivity(); syncPush()
            if (mutable.value.user == null) closeBilling() else playBilling?.restore()
            if (mutable.value.user != null && !mutable.value.working) refresh()
            val current = mutable.value
            if (current.screen == "Markets" && !current.searched && current.searchQuery.trim().length >= 2) search(current.searchQuery)
        }
    }
    private fun startDailyStreak() {
        if (!foreground || mutable.value.user == null || streakJob?.isActive == true) return
        val tracker = streakTracker
        streakJob = viewModelScope.launch {
            while (isActive && foreground && mutable.value.user != null && tracker === streakTracker) {
                val now = Instant.now()
                // Do not queue optional work ahead of a trade or another explicit user action.
                if (!mutable.value.working && tracker.shouldRecord(now)) {
                    tracker.attempted(now)
                    try {
                        val result = api.mutate("progression/check-in")
                        if (isActive && tracker === streakTracker && mutable.value.user != null) {
                            if (result.optBoolean("checkedInToday")) tracker.confirmed(result.text("lastCheckInDate"), result.text("checkInZoneId"))
                            putData("progression", result)
                            mutable.update { it.copy(sectionErrors = it.sectionErrors - "dailyStreak") }
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: SessionExpired) {
                        mutable.value = AppState(restoring = false, error = "Your session has expired. Please sign in again.")
                        streamJob?.cancel(); streamJob = null
                        break
                    } catch (_: Exception) {
                        if (isActive && tracker === streakTracker) mutable.update { it.copy(sectionErrors = it.sectionErrors +
                            ("dailyStreak" to "Your daily streak will sync automatically when the connection is available.")) }
                    }
                }
                delay(60_000)
            }
        }
    }
    private fun startStream() {
        if (!foreground || mutable.value.user == null || streamJob?.isActive == true) return
        streamJob = viewModelScope.launch {
            while (isActive && foreground && mutable.value.user != null) {
                mutable.update { it.copy(streamStatus = "CONNECTING") }
                try {
                    api.currentUser() // Check revocation before reconnecting a read-only stream.
                    api.quotes().collect { tick ->
                        if (tick.optBoolean("streamConnected")) mutable.update { it.copy(streamStatus = "CONNECTED") }
                        else applyTick(tick)
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: SessionExpired) {
                    mutable.value = AppState(restoring = false, error = "Your session has expired. Please sign in again.")
                    break
                } catch (_: Exception) { }
                mutable.update { it.copy(streamStatus = "RECONNECTING") }
                delay(5000)
            }
        }
    }
    private fun applyTick(tick: JSONObject) {
        val old = mutable.value
        if (tick.text("marketRegion") != old.region || tick.decimal("lastPrice") == null) return
        val key = tick.text("instrumentKey")
        if (key.isBlank()) return
        val at = try { Instant.parse(tick.text("exchangeTimestamp")) } catch (_: Exception) { return }
        val now = Instant.now()
        if (at.isAfter(now.plusSeconds(5))) return
        val status = if (old.data["market"]?.text("phase") != "REGULAR") "CLOSED" else if (at.isBefore(now.minusSeconds(60))) "STALE" else "LIVE"
        val price = tick.decimal("lastPrice")!!
        val previous = tick.decimal("previousClose")
        val change = previous?.let { price.subtract(it) }
        val percentage = if (previous != null && previous.signum() > 0) change!!.multiply(BigDecimal(100)).divide(previous, 4, RoundingMode.HALF_UP) else null
        fun patch(json: JSONObject): JSONObject {
            val existing = try { Instant.parse(json.text("exchangeTimestamp")) } catch (_: Exception) { null }
            if (existing != null && at.isBefore(existing)) return json
            return JSONObject(json.toString()).put("lastPrice", price).put("value", price).put("change", change ?: JSONObject.NULL)
                .put("changePercent", percentage ?: JSONObject.NULL).put("dataStatus", status).put("exchangeTimestamp", at.toString()).put("pricingSource", tick.optString("pricingSource", "UNKNOWN"))
        }
        mutable.update { state ->
            val watch = state.data["watchlist"]?.let { source ->
                JSONObject(source.toString()).put("items", org.json.JSONArray(source.objects("items").map { if (it.text("instrumentKey") == key) patch(it) else it }))
            }
            val indices = state.lists["indices"]?.map { if (it.text("instrumentKey") == key) patch(it) else it }
            val quote = if ((state.selected?.key?.ifBlank { state.quote?.key.orEmpty() }) == key && state.quote != null && (state.quote.at.isBlank() || try { !at.isBefore(Instant.parse(state.quote.at)) } catch (_: Exception) { true }))
                state.quote.copy(price = price, previous = previous ?: state.quote.previous, status = status, at = at.toString(), pricingSource = tick.optString("pricingSource", "UNKNOWN"),
                    high = tick.decimal("high") ?: state.quote.high, low = tick.decimal("low") ?: state.quote.low,
                    open = tick.decimal("open") ?: state.quote.open, volume = tick.decimal("volume")?.toLong() ?: state.quote.volume) else state.quote
            state.copy(quote = quote, data = if (watch == null) state.data else state.data + ("watchlist" to watch), lists = if (indices == null) state.lists else state.lists + ("indices" to indices))
        }
    }
    override fun onCleared() { closeBilling(); stockSearch.cancel(); pendingEmailLink = null; activityJob?.cancel(); streakJob?.cancel(); streamJob?.cancel(); super.onCleared() }
    fun refresh() = runAction { loadPage() }
    fun refreshUser() = runAction { readAccounts() }
    fun loadPortfolio() = refresh()
    private suspend fun readAccounts() {
        val user = api.currentUser()
        val accounts = api.accounts()
        val old = mutable.value
        val selected = accounts.find { it.id == old.accountId }
            ?: accounts.firstOrNull { it.region == old.region && it.kind == "STANDARD" }
            ?: accounts.firstOrNull { it.region == old.region }
        mutable.update { it.copy(user = user.copy(accounts = accounts), accountId = selected?.id.orEmpty()) }
    }
    fun changeRegion(region: String) {
        if (mutable.value.working || region !in listOf("INDIA", "UNITED_STATES")) return
        cancelSearch()
        val account = mutable.value.user?.accounts?.firstOrNull { it.region == region && it.kind == "STANDARD" }
            ?: mutable.value.user?.accounts?.firstOrNull { it.region == region }
        mutable.update { it.copy(region = region, accountId = account?.id.orEmpty(), portfolio = null,
            instruments = emptyList(), selected = null, quote = null, candles = emptyList(), searched = false,
            data = emptyMap(), lists = emptyMap(), sectionErrors = emptyMap(),
            screen = when (it.screen) { "Stock" -> "Markets"; "Finwiz chat" -> "Finwiz"; else -> it.screen }, activeChatId = null, searchQuery = "", searchError = null) }
        refresh()
    }
    fun selectAccount(id: String) {
        if (mutable.value.working) return
        val account = mutable.value.user?.accounts?.find { it.id == id } ?: return
        cancelSearch()
        mutable.update { it.copy(accountId = id, region = account.region, portfolio = null,
            data = emptyMap(), lists = emptyMap(), sectionErrors = emptyMap(), selected = null, quote = null,
            candles = emptyList(), instruments = emptyList(), searched = false,
            screen = when (it.screen) { "Stock" -> "Markets"; "Finwiz chat" -> "Finwiz"; else -> it.screen }, activeChatId = null, searchQuery = "", searchError = null) }
        refresh()
    }
    fun search(query: String) {
        if (mutable.value.user == null) return
        val text = query.take(100)
        mutable.update { it.copy(screen = "Markets", searchQuery = text, instruments = emptyList(),
            searched = false, searchLoading = text.trim().length >= 2, searchError = null) }
        stockSearch.request(mutable.value.region, text, { result ->
            mutable.update { it.copy(instruments = result, searched = true, searchLoading = false) }
        }, { failure ->
            if (failure is SessionExpired) {
                mutable.value = AppState(restoring = false, error = "Your session has expired. Please sign in again.")
            } else mutable.update { it.copy(searchLoading = false, searchError = "Search unavailable. Please try again.") }
        })
    }
    fun selectStock(instrument: Instrument) {
        if (mutable.value.working || instrument.region != mutable.value.region) return
        cancelSearch()
        mutable.update { it.copy(selected = instrument, screen = "Stock", quote = null, candles = emptyList(),
            data = it.data - "stockInsights" - "companyNews", chartMonths = 1, insightPeriod = "quarterly",
            recentStocks = (listOf(instrument) + it.recentStocks.filterNot { recent -> recent.symbol == instrument.symbol && recent.exchange == instrument.exchange && recent.region == instrument.region }).take(10)) }
        refresh()
    }
    fun chartRange(months: Long) = runAction {
        val instrument = mutable.value.selected ?: return@runAction
        mutable.update { it.copy(chartMonths = months, candles = emptyList()) }
        section("chart") { val result = api.candles(instrument, months); mutable.update { it.copy(candles = result) } }
    }
    fun financialPeriod(period: String) = runAction {
        val instrument = mutable.value.selected ?: return@runAction
        mutable.update { it.copy(insightPeriod = period, data = it.data - "stockInsights") }
        section("stockInsights") { putData("stockInsights", api.insights(instrument, period)) }
    }
    private fun putData(key: String, value: JSONObject) { mutable.update { it.copy(data = it.data + (key to value)) } }
    private fun putList(key: String, value: List<JSONObject>) { mutable.update { it.copy(lists = it.lists + (key to value)) } }
    private suspend fun read(key: String, path: String, params: Map<String, String> = emptyMap()) = section(key) { putData(key, api.objectData(path, params)) }
    private suspend fun list(key: String, path: String, params: Map<String, String> = emptyMap()) = section(key) { putList(key, api.arrayData(path, params)) }
    private suspend fun section(key: String, action: suspend () -> Unit) {
        mutable.update { it.copy(sectionErrors = it.sectionErrors - key) }
        try { action() } catch (cancelled: CancellationException) { throw cancelled }
        catch (expired: SessionExpired) { throw expired }
        catch (failure: Exception) { mutable.update { it.copy(sectionErrors = it.sectionErrors + (key to failureMessage(failure))) } }
    }
    private suspend fun portfolio() {
        val id = mutable.value.accountId
        if (id.isBlank()) return
        section("portfolio") { val result = api.accountPortfolio(id); mutable.update { it.copy(portfolio = result) } }
    }
    private suspend fun market() {
        val region = mutable.value.region
        read("market", "market/status", mapOf("exchange" to if (region == "INDIA") "NSE" else "NASDAQ"))
        list("indices", "market/indices", mapOf("marketRegion" to region))
        read("movers", "market/movers", mapOf("marketRegion" to region))
    }
    private suspend fun loadPage() {
        val id = mutable.value.accountId
        when (mutable.value.screen) {
            "Home" -> {
                portfolio(); read("onboarding", "onboarding"); read("journey", "onboarding/journey"); read("learnerHome", "learner/home"); read("notifications", "notifications"); list("reflections", "reflections")
                if (id.isNotBlank()) {
                    list("trades", "accounts/$id/trades")
                    read("homeHistory", "accounts/$id/portfolio/history", mapOf("days" to "30"))
                }
            }
            "F&O" -> loadDerivatives()
            "Markets" -> { market(); portfolio(); read("watchlist", "watchlists/default") }
            "Learn" -> { read("progression", "progression"); read("journey", "onboarding/journey"); read("onboarding", "onboarding") }
            "Learner profile" -> read("learnerProfile", "learner/profile")
            "Notifications" -> { read("notifications", "notifications"); read("notificationPreferences", "notifications/preferences") }
            "Reflections" -> { list("reflections", "reflections"); if (id.isNotBlank()) list("journalOrders", "accounts/$id/orders") }
            "Watchlist" -> { read("watchlist", "watchlists/default"); read("market", "market/status", mapOf("exchange" to if (mutable.value.region == "INDIA") "NSE" else "NASDAQ")) }
            "Stock" -> mutable.value.selected?.let { instrument ->
                read("market", "market/status", mapOf("exchange" to instrument.exchange))
                section("quote") { val quote = api.quote(instrument); mutable.update { it.copy(quote = quote) } }
                section("chart") { val candles = api.candles(instrument, mutable.value.chartMonths); mutable.update { it.copy(candles = candles) } }
                section("stockInsights") { putData("stockInsights", api.insights(instrument, mutable.value.insightPeriod)) }
                section("companyNews") { putData("companyNews", api.companyNews(instrument)) }
                read("watchlist", "watchlists/default")
            }
            "Portfolio", "Portfolio analysis" -> {
                portfolio()
                if (id.isNotBlank()) { read("analytics", "accounts/$id/portfolio/analytics"); read("insights", "accounts/$id/portfolio/insights"); read("history", "accounts/$id/portfolio/history", mapOf("days" to "30")); list("sectors", "accounts/$id/portfolio/sectors") }
            }
            "Orders" -> if (id.isNotBlank()) { list("orders", "accounts/$id/orders"); list("trades", "accounts/$id/trades"); list("ledger", "accounts/$id/ledger"); portfolio() }
            "Scenario Lab" -> { list("scenarios", "scenarios"); read("credits", "scenarios/credits") }
            "Learning path" -> { section("progression") { putData("progression", api.mutate("progression/visit")) }; read("journey", "onboarding/journey") }
            "Competitions" -> { section("board") { putData("board", api.mutate("competitions/current/visit")) }; list("leagues", "leagues"); read("journey", "onboarding/journey") }
            "Campus" -> { read("campus", "campus"); list("institutions", "campus/institutions"); read("membershipRequest", "campus/membership-request")
                if (mutable.value.data["campus"]?.optBoolean("platformAdmin") == true) list("campusVerificationQueue", "campus/admin/verification-requests")
                mutable.value.data["campus"]?.optJSONObject("membership")?.text("institutionId")?.takeIf { it.isNotBlank() }?.let { campusWorkspace(it) } }
            "Account" -> { readAccounts(); read("subscription", "subscription") }
            "Profile & security" -> { readAccounts(); list("sessions", "auth/sessions"); list("events", "auth/events") }
            "Subscriptions" -> { readAccounts(); read("subscription", "subscription"); read("billingHistory", "billing"); connectBilling() }
            "Rewards" -> read("rewards", "rewards")
            "Wallet" -> { readAccounts(); portfolio(); mutable.value.accountId.takeIf { it.isNotBlank() }?.let { account -> list("ledger", "accounts/$account/ledger") } }
            "Weekly reports" -> { read("reportPreference", "reports/weekly/preferences"); list("reports", "reports/weekly") }
        }
    }
    fun createReferralCode() = runAction { putData("rewards", api.mutate("rewards/code")) }

    private fun updateDerivatives(change: (DerivativesState) -> DerivativesState) {
        mutable.update { it.copy(derivatives = change(it.derivatives)) }
    }
    private suspend fun loadDerivatives() {
        updateDerivatives { it.copy(error = null, chain = emptyList(), portfolio = null, review = null) }
        val enabled = api.objectData("derivatives/capability").optBoolean("enabled")
        updateDerivatives { it.copy(enabled = enabled) }
        if (!enabled) return
        try {
            val portfolio = api.objectData("derivatives/portfolio")
            updateDerivatives { it.copy(portfolio = portfolio) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (expired: SessionExpired) { throw expired }
        catch (_: Exception) { updateDerivatives { it.copy(error = "Wallet and fills could not be loaded. Refresh before placing another order.") } }
        try {
            val current = mutable.value.derivatives
            val expiries = api.derivativeExpiries(current.underlying)
            val expiry = current.expiry.takeIf { it in expiries } ?: expiries.firstOrNull().orEmpty()
            updateDerivatives { it.copy(expiries = expiries, expiry = expiry) }
            if (expiry.isNotBlank()) {
                val chain = api.arrayData("derivatives/chain", mapOf("underlying" to current.underlying, "expiry" to expiry, "offset" to current.offset.toString()))
                updateDerivatives { it.copy(chain = chain) }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (expired: SessionExpired) { throw expired }
        catch (_: Exception) { updateDerivatives { it.copy(error = listOfNotNull(it.error, "Contract discovery could not be loaded. Wallet and fills are shown separately.").joinToString(" ")) } }
    }

    fun derivativeMarket(underlying: String, expiry: String = "", offset: Int = 0) = runAction {
        require(underlying in listOf("NSE_INDEX|Nifty 50", "NSE_INDEX|Nifty Bank") && offset in 0..1000)
        updateDerivatives { it.copy(underlying = underlying, expiry = expiry, offset = offset, ticket = null, review = null) }
        loadDerivatives()
    }
    suspend fun derivativeRefreshQuotes(owner: String) {
        val current = mutable.value.derivatives
        if (mutable.value.user?.id != owner || mutable.value.working || current.expiry.isBlank()) return
        val chain = api.arrayData("derivatives/chain", mapOf("underlying" to current.underlying, "expiry" to current.expiry, "offset" to current.offset.toString()))
        if (mutable.value.user?.id == owner && mutable.value.derivatives.underlying == current.underlying && mutable.value.derivatives.expiry == current.expiry && mutable.value.derivatives.offset == current.offset) {
            updateDerivatives { it.copy(chain = chain) }
        }
    }
    suspend fun derivativeRead(owner: String, path: String, params: Map<String, String> = emptyMap()): JSONObject {
        check(mutable.value.user?.id == owner)
        val result = api.objectData("derivatives/$path", params)
        check(mutable.value.user?.id == owner)
        return result
    }
    suspend fun derivativePending(owner: String): List<JSONObject> {
        check(mutable.value.user?.id == owner)
        val result = api.arrayData("derivatives/pending")
        check(mutable.value.user?.id == owner)
        return result
    }
    suspend fun derivativeWrite(owner: String, path: String, method: String, body: JSONObject): JSONObject =
        api.mutate("derivatives/$path", method, body, expectedUserId = owner)

    fun derivativeTicket(leg: DerivativeLeg?) {
        if (mutable.value.working || mutable.value.derivatives.uncertain != null) return
        updateDerivatives { it.copy(ticket = leg, review = null) }
    }
    fun derivativeBasket(legs: List<DerivativeLeg>) {
        if (mutable.value.working || mutable.value.derivatives.uncertain != null) return
        if (legs.size > 4 || legs.map { it.contract.text("id") }.distinct().size != legs.size ||
            legs.any { it.action !in listOf("OPEN_LONG", "OPEN_SHORT") } ||
            legs.map { it.contract.text("underlyingKey") to it.contract.text("expiry") }.distinct().size > 1) {
            mutable.update { it.copy(error = "Use up to four distinct opening contracts on the same index and expiry.") }; return
        }
        updateDerivatives { it.copy(basket = legs, review = null) }
    }
    fun derivativeReview(basket: Boolean) = runAction {
        val d = mutable.value.derivatives
        require(d.uncertain == null && d.legs(basket).all { it.valid } && d.legs(basket).size in (if (basket) 2..4 else 1..1))
        updateDerivatives { it.copy(review = null) }
        val result = api.mutate(if (basket) "derivatives/baskets/preview" else "derivatives/preview", body = d.payload(basket), expectedUserId = mutable.value.user!!.id)
        updateDerivatives { it.copy(basketReview = basket, review = DerivativeReview(d.signature(basket), result, android.os.SystemClock.elapsedRealtime() + 30_000)) }
    }
    fun derivativeAcknowledge(accepted: Boolean) {
        if (!mutable.value.working) updateDerivatives { it.copy(review = it.review?.copy(accepted = accepted)) }
    }
    fun derivativeSubmit(retry: Boolean = false) = runAction {
        val d = mutable.value.derivatives
        val owner = mutable.value.user!!.id
        val submission = if (retry) requireNotNull(d.uncertain) else {
            val review = requireNotNull(d.review)
            require(d.uncertain == null && review.accepted && review.valid(d.signature(d.basketReview), android.os.SystemClock.elapsedRealtime()))
            val key = UUID.randomUUID().toString()
            DerivativeSubmission(review.signature, key, d.payload(d.basketReview).put("requestKey", key).toString(), d.basketReview)
        }
        // Freeze the exact reviewed payload before the network call. Never automatically retry a write.
        updateDerivatives { it.copy(uncertain = submission) }
        val result = api.mutate(if (submission.basket) "derivatives/baskets/orders" else "derivatives/orders", body = JSONObject(submission.body), expectedUserId = owner)
        updateDerivatives { it.copy(uncertain = null, review = null, ticket = null, basket = if (submission.basket) emptyList() else it.basket) }
        mutable.update { it.copy(notice = if (submission.basket) "Virtual basket filled: ${result.objects("fills").size} legs." else "Virtual order filled.") }
        loadDerivatives()
    }
    fun derivativeDiscardUncertain() {
        if (!mutable.value.working) updateDerivatives { it.copy(uncertain = null, review = null, ticket = null, basket = emptyList()) }
    }

    fun watch(instrument: Instrument) = runAction {
        putData("watchlist", api.addToWatchlist(instrument))
        mutable.update { it.copy(notice = "Added ${instrument.symbol} to My Watchlist.") }
    }
    fun removeWatch(id: String) = runAction { putData("watchlist", api.mutate("watchlists/default/items/$id", "DELETE")) }
    fun estimate(draft: OrderDraft) = runAction {
        mutable.update { it.copy(data = it.data - "charges") }
        val price = if (draft.type == "LIMIT") draft.limit else mutable.value.quote?.price
        require(price != null && price.signum() > 0)
        putData("charges", api.objectData("trading/charges/estimate", mapOf("exchange" to draft.instrument.exchange,
            "side" to draft.side, "turnover" to price.multiply(BigDecimal(draft.quantity)).toPlainString())))
    }
    fun placeOrder(draft: OrderDraft) = runAction {
        require(draft.accountId == mutable.value.accountId && mutable.value.account?.active == true)
        val key = pendingOrder?.takeIf { it.first == draft }?.second ?: UUID.randomUUID().toString()
        pendingOrder = draft to key
        val result = api.mutate("accounts/${draft.accountId}/orders", body = draft.payload(), idempotencyKey = key)
        pendingOrder = null
        putData("orderResult", result)
        mutable.update { it.copy(notice = "${result.text("symbol")} · ${result.text("status")}. ${result.text("rejectionReason")}") }
        portfolio()
        list("orders", "accounts/${draft.accountId}/orders")
        read("journey", "onboarding/journey")
    }
    fun cancelOrder(id: String) = runAction {
        api.mutate("accounts/${mutable.value.accountId}/orders/$id", "DELETE")
        loadPage(); mutable.update { it.copy(notice = "Order canceled. Reserved cash or shares have been released.") }
    }
    fun modifyOrder(id: String, quantity: Long, limit: BigDecimal) = runAction {
        require(quantity > 0 && limit.signum() > 0 && mutable.value.account?.active == true)
        api.mutate("accounts/${mutable.value.accountId}/orders/$id", "PUT", JSONObject().put("quantity", quantity).put("limitPrice", limit))
        loadPage()
        mutable.update { it.copy(notice = "Pending order updated. Reservations have been recalculated.") }
    }
    fun history(days: Int) = runAction {
        mutable.update { it.copy(data = it.data - "history") }
        read("history", "accounts/${mutable.value.accountId}/portfolio/history", mapOf("days" to days.toString()))
    }
    fun scenario(definition: JSONObject, title: String, shocks: List<BigDecimal>) = runAction {
        val id = mutable.value.accountId
        require(id.isNotBlank())
        val body = JSONObject().put("scenarioId", definition.getString("id")).put("version", definition.getInt("version"))
        if (definition.getString("id") == "custom") body.put("title", title.trim()).put("customShocks", org.json.JSONArray(shocks))
        val signature = "$id:$body"
        val requestId = pendingScenario?.takeIf { it.first == signature }?.second ?: UUID.randomUUID().toString()
        pendingScenario = signature to requestId
        putData("scenarioResult", api.mutate("accounts/$id/scenarios", body = body.put("requestId", requestId)))
        pendingScenario = null
        read("credits", "scenarios/credits")
        read("journey", "onboarding/journey")
    }
    fun refreshJourney() {
        if (!foreground || mutable.value.working || journeyJob?.isActive == true) return
        val userId = mutable.value.user?.id ?: return
        journeyJob = viewModelScope.launch {
            try {
                val result = api.objectData("onboarding/journey")
                if (foreground && mutable.value.user?.id == userId) putData("journey", result)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Explicit refresh handles errors; optional polling preserves notices. */ }
        }
    }
    fun onboarding(action: String) = runAction {
        putData("onboarding", api.mutate("onboarding/$action"))
        read("journey", "onboarding/journey")
        if (action == "introduction/complete") openScreen("Markets")
    }
    fun premiumBoard(enroll: Boolean = false) = runAction {
        if (enroll) putData("premiumBoard", api.mutate("competitions/premium/enroll")) else read("premiumBoard", "competitions/premium")
    }
    fun enroll() = runAction { putData("board", api.mutate("competitions/current/enroll")) }
    fun league(id: String) = runAction { read("league", "leagues/$id") }
    fun createLeague(name: String) = runAction {
        val result = api.mutate("leagues", body = JSONObject().put("name", name.trim()))
        putData("league", result.getJSONObject("league")); putData("invite", result); list("leagues", "leagues")
    }
    fun joinLeague(code: String) = runAction {
        putData("league", api.mutate("leagues/join", body = JSONObject().put("inviteCode", code.trim())))
        list("leagues", "leagues")
    }
    fun leagueAction(id: String, action: String) = runAction {
        when (action) {
            "rotate" -> putData("invite", api.mutate("leagues/$id/invite/rotate"))
            "leave" -> { api.mutate("leagues/$id/leave"); mutable.update { it.copy(data = it.data - "league" - "invite") }; list("leagues", "leagues") }
            "delete" -> { api.mutate("leagues/$id", "DELETE"); mutable.update { it.copy(data = it.data - "league" - "invite") }; list("leagues", "leagues") }
        }
    }
    fun campusSearch(query: String) = runAction { list("institutions", "campus/institutions", mapOf("q" to query.trim())) }
    fun openCampus(id: String) = runAction { campusWorkspace(id) }
    private suspend fun campusWorkspace(id: String) {
        putData("selectedInstitution", JSONObject().put("id", id))
        mutable.update { it.copy(data = it.data - "campusWorkspace" - "campusBoard" - "campusManagement") }
        read("campusWorkspace", "campus/institutions/$id")
        if (mutable.value.data["campusWorkspace"]?.text("viewerRole") in listOf("ORGANIZER", "ADMIN")) read("campusManagement", "campus/institutions/$id/manage")
    }
    fun campusApply(note: String) = runAction {
        val id = mutable.value.data["selectedInstitution"]?.text("id") ?: return@runAction
        putData("membershipRequest", api.mutate("campus/institutions/$id/membership-requests", body = JSONObject().put("note", note.trim())))
    }
    fun cancelCampusRequest(id: String) = runAction { api.mutate("campus/membership-requests/$id/cancel"); read("membershipRequest", "campus/membership-request") }
    fun campusVerification(name: String, domain: String, website: String) = runAction {
        api.mutate("campus/verification-requests", body = JSONObject().put("institutionName", name.trim()).put("emailDomain", domain.trim()).put("websiteUrl", website.trim()))
        read("campus", "campus")
    }
    fun campusBoard(id: String) = runAction {
        val institution = mutable.value.data["selectedInstitution"]?.text("id") ?: return@runAction
        read("campusBoard", "campus/institutions/$institution/competitions/$id")
    }
    fun campusBoardAction(action: String, note: String = "") = runAction {
        val institution = mutable.value.data["selectedInstitution"]?.text("id") ?: return@runAction
        val competition = mutable.value.data["campusBoard"]?.getJSONObject("competition")?.text("id") ?: return@runAction
        api.mutate("campus/institutions/$institution/competitions/$competition/$action", body = if (action == "cancel") JSONObject().put("note", note.trim()) else JSONObject())
        read("campusBoard", "campus/institutions/$institution/competitions/$competition")
    }
    fun createCampusCompetition(title: String, start: String, end: String, capacity: Int) = runAction {
        val institution = mutable.value.data["selectedInstitution"]?.text("id") ?: return@runAction
        val body = JSONObject().put("title", title.trim()).put("startsAt", start.ifBlank { null } ?: JSONObject.NULL).put("endsAt", end).put("capacity", capacity)
        api.mutate("campus/institutions/$institution/competitions", body = body)
        campusWorkspace(institution)
    }
    fun campusReview(id: String, approved: Boolean, note: String) = runAction {
        val institution = mutable.value.data["selectedInstitution"]?.text("id") ?: return@runAction
        api.mutate("campus/institutions/$institution/membership-requests/$id/review", body = JSONObject().put("approve", approved).put("note", note.trim()))
        read("campusManagement", "campus/institutions/$institution/manage")
    }

    fun campusLeave(note: String) = runAction {
        val institution = mutable.value.data["campus"]?.optJSONObject("membership")?.text("institutionId") ?: return@runAction
        val user = mutable.value.user?.id?.takeIf { it.isNotBlank() } ?: return@runAction
        api.mutate("campus/institutions/$institution/members/$user/remove", body = JSONObject().put("note", note.trim()))
        read("campus", "campus")
        mutable.update { it.copy(data = it.data - "selectedInstitution" - "campusWorkspace" - "campusManagement" - "campusBoard") }
    }
    fun campusMember(target: String, role: String?, note: String = "") = runAction {
        val institution = mutable.value.data["selectedInstitution"]?.text("id") ?: return@runAction
        require(role == null || role in listOf("ORGANIZER", "MEMBER"))
        api.mutate("campus/institutions/$institution/members/$target/${if (role == null) "remove" else "role"}",
            body = if (role == null) JSONObject().put("note", note.trim()) else JSONObject().put("role", role))
        read("campus", "campus")
        if (target == mutable.value.user?.id && role == null) {
            mutable.update { it.copy(data = it.data - "selectedInstitution" - "campusWorkspace" - "campusManagement" - "campusBoard") }
        } else campusWorkspace(institution)
    }
    fun campusSuspension(institution: String, suspended: Boolean, note: String) = runAction {
        api.mutate("campus/institutions/$institution/suspension", body = JSONObject().put("suspended", suspended).put("note", note.trim()))
        campusWorkspace(institution)
    }
    fun campusRecovery(institution: String, email: String, note: String) = runAction {
        api.mutate("campus/institutions/$institution/organizer-recovery", body = JSONObject().put("email", email.trim()).put("note", note.trim()))
        campusWorkspace(institution)
    }
    fun campusVerificationReview(id: String, approve: Boolean, note: String) = runAction {
        api.mutate("campus/admin/verification-requests/$id/${if (approve) "approve" else "reject"}", body = JSONObject().put("note", note.trim()))
        list("campusVerificationQueue", "campus/admin/verification-requests")
    }

    fun openLesson(id: String) {
        if (learningModules.none { it.id == id }) return
        mutable.update { it.copy(learningModule = id) }; openScreen("Finwiz lesson")
    }
    fun markLessonRead(id: String) {
        if (learningModules.none { it.id == id }) return
        val read = mutable.value.readModules + id
        mutable.value.user?.email?.let { preferences.edit().putStringSet("lessons:$it", read).apply() }
        mutable.update { it.copy(readModules = read) }
    }
    fun newChat(topic: String = "LEARN", symbol: String = "", experience: String = "BEGINNER") {
        if (mutable.value.working || learningModules.none { it.id == topic }) return
        val chat = FinwizConversation(UUID.randomUUID().toString(), "New conversation", mutable.value.region,
            topic, symbol.trim().take(32), experience)
        mutable.update { it.copy(chats = (listOf(chat) + it.chats).take(10), activeChatId = chat.id) }
        openScreen("Finwiz chat")
    }
    fun openChat(id: String) {
        if (mutable.value.working || mutable.value.chats.none { it.id == id && it.region == mutable.value.region }) return
        mutable.update { it.copy(activeChatId = id) }; openScreen("Finwiz chat")
    }
    fun startChatWithQuestion(topic: String, question: String) {
        if (mutable.value.user == null || mutable.value.working || question.trim().length !in 1..2000 || learningModules.none { it.id == topic }) return
        val current = mutable.value.activeChat
        if (current != null && current.region == mutable.value.region && current.topic == topic && current.symbol.isBlank()) {
            if (current.messages.size < 40) askChat(question)
            return
        }
        val chat = FinwizConversation(UUID.randomUUID().toString(), "New conversation", mutable.value.region, topic)
        mutable.update { it.copy(chats = (listOf(chat) + it.chats).take(10), activeChatId = chat.id,
            screen = "Finwiz", error = null, notice = null) }
        askChat(question)
    }
    fun deleteChat(id: String) {
        if (mutable.value.working) return
        mutable.update { it.copy(chats = it.chats.filterNot { chat -> chat.id == id },
            activeChatId = if (it.activeChatId == id) null else it.activeChatId,
            screen = if (it.activeChatId == id) "Finwiz" else it.screen) }
    }
    fun askChat(question: String) {
        if (!mutable.value.working) finwizJob = launchAction {
            submitFinwizQuestion(question)
        }
    }

    suspend fun reportFinwizAnswer(owner: String, receipt: String, answer: String, reason: String) {
        api.mutate("finwiz/reports", body = JSONObject()
            .put("receipt", receipt).put("answer", answer).put("reason", reason), expectedUserId = owner)
    }

    fun stopFinwiz() { finwizJob?.cancel() }

    private suspend fun submitFinwizQuestion(question: String) {
        val chat = mutable.value.activeChat ?: return
        require(chat.region == mutable.value.region && question.trim().length in 1..2000)
        require(chat.messages.size < 40)
        val message = FinwizMessage(UUID.randomUUID().toString(), "user", question.trim())
        val messages = chat.messages + message
        mutable.update { it.copy(finwizWaiting = true, chats = it.chats.map { item -> if (item.id == chat.id) item.copy(
            title = if (item.messages.isEmpty()) question.trim().take(60) else item.title, messages = messages) else item }) }
        val body = JSONObject().put("requestId", message.id).put("question", question.trim()).put("topic", chat.topic).put("experienceLevel", chat.experience)
            .put("marketRegion", chat.region)
        finwizLearningReference(chat.messages)?.let { body.put("learningReference", it) }
        if (chat.symbol.isNotBlank()) body.put("symbol", chat.symbol).put("exchange", if (chat.region == "INDIA") "NSE" else "NASDAQ")
        try {
            val result = api.mutate("finwiz/ask", body = body)
            val answer = FinwizMessage(UUID.randomUUID().toString(), "assistant", result.text("answer").take(24000),
                result.text("provider"), result.text("generatedAt"), result.text("disclaimer"), result.strings("suggestedQuestions"), result.text("finwizTier"),
                result.text("learningReference"), result.text("answerKind"), result.text("dataAsOf"),
                result.objects("sources").mapNotNull { source ->
                    val url = source.text("url")
                    val title = source.text("title")
                    if (title.isNotBlank() && safeFinwizReference(url)) FinwizReference(title, url) else null
                }, result.optJSONObject("aiAllowance")?.let { FinwizAllowance(it.optInt("dailyLimit"), it.optInt("remaining")) }, result.text("reportReceipt"))
            mutable.update { it.copy(chats = it.chats.map { item -> if (item.id == chat.id) item.copy(messages = messages + answer) else item }) }
            read("journey", "onboarding/journey")
        } catch (cancelled: CancellationException) {
            val updated = FinwizMessage(UUID.randomUUID().toString(), "error", "Stopped waiting for this answer.")
            mutable.update { it.copy(chats = it.chats.map { item ->
                if (item.id == chat.id && item.messages == messages) item.copy(messages = messages + updated) else item
            }) }
            throw cancelled
        } catch (expired: SessionExpired) { throw expired }
        catch (failure: Exception) {
            val error = FinwizMessage(UUID.randomUUID().toString(), "error", failureMessage(failure))
            mutable.update { it.copy(chats = it.chats.map { item -> if (item.id == chat.id) item.copy(messages = messages + error) else item }) }
        } finally {
            mutable.update { it.copy(finwizWaiting = false) }
        }
    }
    fun saveLearnerProfile(level: String, objective: String, market: String) = runAction {
        putData("learnerProfile", api.mutate("learner/profile", "PUT", learnerProfilePayload(level, objective, market)))
        mutable.update { it.copy(notice = "Learning preferences saved across your devices.") }
    }
    fun useRecommendation() {
        val recommendation = mutable.value.data["learnerHome"]?.optJSONObject("recommendation") ?: return
        val route = learnerDestination(recommendation.text("href")) ?: return
        val id = recommendation.text("id"); val owner = mutable.value.user?.id ?: return
        openScreen(route)
        if (id.matches(Regex("[A-Za-z0-9_-]{1,100}"))) viewModelScope.launch {
            try { api.mutate("learner/recommendations/$id/used", expectedUserId = owner) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Optional analytics never blocks navigation. */ }
        }
    }
    fun notificationRead(id: String, href: String?) = runAction {
        java.util.UUID.fromString(id); api.mutate("notifications/$id/read"); read("notifications", "notifications")
        href?.let(::learnerDestination)?.let(::openScreen)
    }
    fun notificationsReadAll() = runAction { api.mutate("notifications/read-all"); read("notifications", "notifications") }
    fun notificationPreference(name: String, enabled: Boolean) = runAction {
        require(name in notificationPreferenceKeys)
        val owner=mutable.value.user?.id ?: return@runAction
        if(name=="pushEnabled" && enabled && (!PushNotifications.configured(getApplication()) || !PushNotifications.permitted(getApplication()))) {
            mutable.update { it.copy(error="Push notifications need app configuration and Android notification permission.") };return@runAction
        }
        if(name=="pushEnabled" && !enabled) PushNotifications.unregister(getApplication(),api,owner)
        val existing = mutable.value.data["notificationPreferences"] ?: return@runAction
        val body = JSONObject(); notificationPreferenceKeys.forEach { body.put(it, if (it == name) enabled else existing.optBoolean(it)) }
        putData("notificationPreferences", api.mutate("notifications/preferences", "PUT", body, expectedUserId=owner))
        if(name=="pushEnabled" && enabled && mutable.value.user?.id==owner) {
            PushNotifications.allow(getApplication(),owner);PushNotifications.sync(getApplication(),api,owner)
        }
    }
    fun linkStrategyOrder(id: String, orderId: String) = runAction {
        java.util.UUID.fromString(id); java.util.UUID.fromString(orderId)
        api.mutate("reflections/$id/order", body = JSONObject().put("orderId", orderId))
        list("reflections", "reflections")
        mutable.update { it.copy(notice = "Existing practice order linked. No new order was placed.") }
    }
    fun saveReflection(id: String?, body: JSONObject) = runAction {
        id?.let { java.util.UUID.fromString(it) }
        api.mutate(if (id == null) "reflections" else "reflections/$id", if (id == null) "POST" else "PUT", body)
        list("reflections", "reflections"); mutable.update { it.copy(notice = "Reflection saved privately to your StoxSim account.") }
    }
    fun deleteReflection(id: String) = runAction {
        java.util.UUID.fromString(id); api.mutate("reflections/$id", "DELETE"); list("reflections", "reflections"); clearData("reflectionAssistance")
    }
    fun reflectionAssistance(id: String, consent: Boolean) = runAction {
        require(consent); java.util.UUID.fromString(id)
        putData("reflectionAssistance", api.mutate("reflections/$id/assistance", body = JSONObject().put("consent", true)))
    }
    fun profile(name: String, email: String, password: String) = runAction {
        val body = JSONObject().put("displayName", name.trim()).put("email", email.trim())
        if (password.isNotEmpty()) body.put("currentPassword", password)
        val user = parseUser(api.mutate("auth/me", "PATCH", body))
        if (user.email.lowercase() != mutable.value.user?.email?.lowercase()) {
            api.endLocalSession()
            mutable.value = AppState(restoring = false, working = true, notice = "Email updated. Sign in again to verify your email. " + EMAIL_GUIDANCE)
        } else mutable.update { it.copy(user = user, notice = "Your profile has been updated.") }
    }
    fun resendVerification() = runAction { api.mutate("auth/email-verification/resend"); mutable.update { it.copy(notice = "Verification email requested. " + EMAIL_GUIDANCE) } }
    fun password(current: String, replacement: String) = runAction {
        api.mutate("auth/me/password", "PATCH", JSONObject().put("currentPassword", current).put("newPassword", replacement))
        api.endLocalSession(); GoogleCredentials.clear(getApplication()); mutable.value = AppState(restoring = false, working = true, notice = "Password updated. Sign in again.")
    }
    fun revokeSession(id: String) = runAction { api.mutate("auth/sessions/$id", "DELETE"); list("sessions", "auth/sessions") }
    fun logoutAll() = runAction { PushNotifications.clear(getApplication()); cancelSearch(); api.mutate("auth/logout-all"); api.endLocalSession(); GoogleCredentials.clear(getApplication()); mutable.value = AppState(restoring = false, working = true, notice = "All sessions signed out.") }
    fun deleteAccount(password: String) = runAction {
        api.mutate("auth/me", "DELETE", JSONObject().put("password", password)); api.endLocalSession()
        mutable.value = AppState(restoring = false, working = true, notice = "Account deleted.")
    }
    fun exportAccount() = runAction { val result = api.mutate("auth/me/export").toString(2); mutable.update { it.copy(export = result) } }
    fun exportSaved() { mutable.update { it.copy(export = null, notice = "Account export saved.") } }
    private suspend fun connectBilling() {
        val userId = mutable.value.user?.id ?: return
        closeBilling()
        mutable.update { it.copy(billing = PlayBillingState(loading = true)) }
        section("playBilling") {
            val config = parsePlayConfiguration(api.objectData("billing/play/config"),
                getApplication<Application>().packageName, BuildConfig.PLAY_LICENSE_TEST)
            if (mutable.value.user?.id != userId) return@section
            if (!config.restoreEnabled) {
                mutable.update { it.copy(billing = PlayBillingState(message = "Subscriptions are not available for purchase yet.")) }
                return@section
            }
            val billing = PlayBilling(getApplication(), userId, config,
                update = { owner, value -> if (mutable.value.user?.id == owner) mutable.update { it.copy(billing = value) } },
                verify = { owner, product, token -> verifyPlayPurchase(owner, product, token) })
            playBilling = billing
            billing.connect()
        }
    }
    fun purchase(activity: android.app.Activity, productId: String) = runAction {
        val owner = mutable.value.user?.id ?: return@runAction
        val client = playBilling ?: return@runAction
        // Recheck before opening Play checkout in case the same learner subscribed on the web.
        val history = api.objectData("billing")
        if (mutable.value.user?.id != owner || playBilling !== client) return@runAction
        putData("billingHistory", history)
        if (!history.optBoolean("googlePlayEnabled")) {
            mutable.update { it.copy(error = "New Google Play subscriptions are paused.") }
            return@runAction
        }
        if (history.optBoolean("checkoutBlocked", true)) {
            mutable.update { it.copy(error = "Manage your existing subscription or checkout before purchasing.") }
            return@runAction
        }
        client.purchase(activity, productId)
    }

    fun refreshBillingStatus() = runAction {
        readAccounts()
        read("subscription", "subscription")
        read("billingHistory", "billing")
        connectBilling()
    }
    fun cancelWebsiteRenewal(id: String) = runAction {
        val owner = mutable.value.user?.id ?: return@runAction
        val purchaseId = UUID.fromString(id)
        api.mutate("billing/subscriptions/$purchaseId/cancel", expectedUserId = owner)
        if (mutable.value.user?.id != owner) return@runAction
        read("billingHistory", "billing")
        read("subscription", "subscription")
        readAccounts()
    }
    fun restorePurchases() { if (mutable.value.user != null) playBilling?.restore() }
    private fun verifyPlayPurchase(owner: String, product: String, token: String) {
        val billing = playBilling ?: return
        if (mutable.value.user?.id != owner) return
        val job = viewModelScope.launch {
            try {
                val purchase = api.mutate("billing/play/verify", body = JSONObject().put("productId", product).put("purchaseToken", token), expectedUserId = owner)
                if (mutable.value.user?.id == owner && playBilling === billing) {
                    val user = api.currentUser()
                    val subscription = api.objectData("subscription")
                    val history = api.objectData("billing")
                    if (mutable.value.user?.id == owner && user.id == owner && playBilling === billing) {
                        mutable.update { it.copy(user = user, data = it.data + ("subscription" to subscription) + ("billingHistory" to history)) }
                        val activeAccess = purchase.text("accessUntil").isNotBlank() &&
                            subscription.text("effectivePlan") == purchase.text("plan")
                        billing.verificationFinished(token, success = true, activeAccess = activeAccess)
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (mutable.value.user?.id == owner && playBilling === billing) billing.verificationFinished(token, false) }
        }
        billingVerifications.add(job)
        job.invokeOnCompletion { billingVerifications.remove(job) }
    }
    fun createSandbox() = runAction {
        val key = pendingSandbox ?: UUID.randomUUID().toString().also { pendingSandbox = it }
        api.mutate("accounts/sandboxes", idempotencyKey = key); pendingSandbox = null
        readAccounts(); read("subscription", "subscription")
    }
    fun reportPreference(enabled: Boolean, zone: String) = runAction {
        putData("reportPreference", api.mutate("reports/weekly/preferences", "PUT", JSONObject().put("enabled", enabled).put("zoneId", zone)))
    }
    fun reportPreview() = runAction { read("reportPreview", "reports/weekly/preview", mapOf("zoneId" to (mutable.value.data["reportPreference"]?.text("zoneId") ?: "Asia/Kolkata"))) }
    fun clearData(key: String) { mutable.update { it.copy(data = it.data - key) } }
    fun clearMessage() { mutable.update { it.copy(error = null, notice = null) } }
    fun logout() = runAction {
        mutable.value.user?.id?.let { PushNotifications.unregister(getApplication(),api,it) }
        closeBilling()
        cancelSearch()
        streakJob?.cancel(); streakJob = null
        streakTracker = DailyStreakTracker()
        streamJob?.cancel(); streamJob = null
        val revoked = api.logout()
        GoogleCredentials.clear(getApplication())
        preferences.edit().putBoolean("last-dark", false).apply()
        pendingOrder = null; pendingScenario = null; pendingSandbox = null
        mutable.value = AppState(restoring = false, working = true,
            notice = if (revoked) "Signed out." else "Signed out on this device. Server sign-out could not be confirmed. Revoke this session from another signed-in device.")
    }
    private fun failureMessage(failure: Exception): String = when (failure) {
        is GoogleSignInFailure -> failure.message.orEmpty()
        is ApiFailure -> failure.message.orEmpty()
        is IOException -> if (failure.message in listOf("Email or password is incorrect.", "Session reconnected. Review the action and try again.")) failure.message!!
            else "Connection interrupted. Refresh to check the result before retrying."
        else -> "Could not load this information. Please try again."
    }
    private fun runAction(action: suspend () -> Unit) {
        launchAction(action)
    }

    private fun launchAction(action: suspend () -> Unit): Job? {
        if (mutable.value.working) return null
        mutable.update { it.copy(working = true, error = null, notice = null) }
        return viewModelScope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: SessionExpired) { cancelSearch(); mutable.value = AppState(restoring = false, working = true, error = "Your session has expired. Please sign in again.") }
            catch (failure: Exception) { mutable.update { it.copy(error = failureMessage(failure)) } }
            finally {
                mutable.update { it.copy(working = false) }
                if (mutable.value.user == null) { closeBilling(); activityJob?.cancel(); activityJob = null; streakJob?.cancel(); streakJob = null; streamJob?.cancel(); streamJob = null } else { startStream(); startDailyStreak(); restartProductActivity() }
                if (pagePending && mutable.value.user != null) { pagePending = false; refresh() }
            }
        }
    }
}
