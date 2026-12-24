package com.aeonhem.familyhub.ui

import android.app.Application
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aeonhem.familyhub.data.CalendarInfo
import com.aeonhem.familyhub.data.CalendarRepository
import com.aeonhem.familyhub.data.DinnerFavouritesClient
import com.aeonhem.familyhub.data.Item
import com.aeonhem.familyhub.data.Kind
import com.aeonhem.familyhub.data.NeedsPasscode
import com.aeonhem.familyhub.data.PARENTS
import com.aeonhem.familyhub.data.SchoolMailClient
import com.aeonhem.familyhub.data.ShoppingClient
import com.aeonhem.familyhub.data.Weather
import com.aeonhem.familyhub.data.WeatherSource
import com.aeonhem.familyhub.data.doneTodayText
import com.aeonhem.familyhub.data.refreshDue
import com.aeonhem.familyhub.data.withChoreDone
import com.aeonhem.familyhub.notify.LocationSharing
import com.aeonhem.familyhub.notify.MemoJobs
import com.aeonhem.familyhub.notify.MemoPush
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

val FAMILY = listOf("Julian", "Sally", "Erlina")

val DEFAULT_DINNER_TIME: LocalTime = LocalTime.of(18, 0)

/** "Friday 25 Dec", the same as the web app. */
val DAY_MEDIUM: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMM", Locale.ENGLISH)

data class HubState(
    val hasPermission: Boolean = false,
    val me: String? = null,
    val calendars: List<CalendarInfo> = emptyList(),
    val calendar: CalendarInfo? = null,
    val choresCalendar: CalendarInfo? = null, // "Family Chores"; null means chores go on [calendar]
    val pickingCalendar: Boolean = false, // the picker is open again; [calendar] stays until a new one is picked
    val pickingPerson: Boolean = false, // the same for [me]
    val items: List<Item> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val weather: Weather? = null,
    val weatherFailed: Boolean = false,
    val favourites: List<String> = emptyList(),
    val favouriteIngredients: Map<String, List<String>> = emptyMap(),
    val message: String? = null, // a short status for the snackbar, e.g. "Added 5 ingredients for Tacos to Shopping"
) {
    val parent: Boolean get() = me in PARENTS
}

private const val WEATHER_EVERY = 60 * 60 * 1000L // Julian asked for hourly
const val WEATHER_CHECK = 5 * 60 * 1000L

class HubViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = CalendarRepository(app.contentResolver)
    private val prefs = app.getSharedPreferences("familyhub", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(
        HubState(
            me = prefs.getString("me", null),
            weather = prefs.getString("weather", null)?.let { WeatherSource.fromJson(it) },
        ),
    )
    val state: StateFlow<HubState> = _state

    private var refreshJob: Job? = null
    private var lastRefresh = 0L
    private var pendingChange: Job? = null

    // A sync touches many rows at once; wait for it to settle, then reload once.
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            pendingChange?.cancel()
            pendingChange = viewModelScope.launch {
                delay(400)
                refresh()
            }
        }
    }
    private var observing = false

    private var weatherJob: Job? = null

    /** MainActivity calls this every few minutes while the app is on screen; it only fetches once the weather is an hour old. */
    fun weatherIfStale() {
        val age = System.currentTimeMillis() - (_state.value.weather?.fetchedAt ?: 0L)
        if (age < WEATHER_EVERY || weatherJob?.isActive == true) return
        weatherJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { WeatherSource.fetch() } }
            result.getOrNull()?.let { prefs.edit().putString("weather", WeatherSource.toJson(it)).apply() }
            _state.update { it.copy(weather = result.getOrDefault(it.weather), weatherFailed = result.isFailure) }
        }
    }

    fun setTheme(p: Palette) {
        prefs.edit().putString("theme", p.name).apply()
        Hub.palette = p
    }

    fun onPermission(granted: Boolean) {
        _state.update { it.copy(hasPermission = granted) }
        if (!granted) return
        if (!observing) {
            getApplication<Application>().contentResolver
                .registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
            observing = true
        }
        viewModelScope.launch {
            val cals = withContext(Dispatchers.IO) { repo.calendars() }
            val savedId = prefs.getLong("calendarId", -1L)
            val saved = cals.firstOrNull { it.id == savedId }
            // Google's Family calendar always wins, so a phone set to someone's
            // own calendar, or to another app's "Family", moves onto the shared
            // one by itself. A pick at least as good as the best stays.
            val best = cals.filter { it.familyRank > 0 && (it.canWrite || it.isGoogleFamily) }.maxByOrNull { it.familyRank }
            val chosen = when {
                saved != null && saved.familyRank >= (best?.familyRank ?: 0) -> saved
                else -> best ?: saved
            }
            val chores = CalendarInfo.pickChores(cals, prefs.getLong("choresCalendarId", -1L), chosen?.id)
            _state.update {
                it.copy(calendars = cals.filter { c -> c.synced || c.isFamily }, calendar = chosen, choresCalendar = chores)
            }
            chosen?.let {
                prefs.edit().putLong("calendarId", it.id).apply()
                withContext(Dispatchers.IO) { repo.ensureSynced(it) }
                MemoJobs.schedule(getApplication<Application>())
            }
            chores?.let {
                prefs.edit().putLong("choresCalendarId", it.id).apply()
                withContext(Dispatchers.IO) { repo.ensureSynced(it) }
            }
            // Re-sent on every start, so the server always has this phone's current push token.
            MemoPush.register(getApplication<Application>())
            refresh()
        }
    }

    fun setMe(name: String) {
        val app = getApplication<Application>()
        val before = prefs.getString("me", null)
        // Never carry on sending this phone's position under the new person's name.
        val stopSharing = before != null && before != name && LocationSharing.enabled(app)
        if (stopSharing) LocationSharing.turnOff(app)
        prefs.edit().putString("me", name).apply()
        _state.update {
            it.copy(
                me = name, pickingPerson = false,
                message = if (stopSharing) "Location sharing is now off, because this phone changed person." else it.message,
            )
        }
        MemoPush.register(app)
    }

    /** Back to "Who's using this phone?" from Settings. Nothing changes until a name is picked. */
    fun changePerson() = _state.update { it.copy(pickingPerson = true) }

    fun keepPerson() = _state.update { it.copy(pickingPerson = false) }

    /** Checks the parents' passcode with the server before a child's phone becomes a parent's. */
    suspend fun checkPasscode(passcode: String): Result<Unit> =
        withContext(Dispatchers.IO) { runCatching { SchoolMailClient().login(passcode.trim()) } }
            .map { prefs.edit().putString("schoolToken", it).apply() }

    fun chooseCalendar(cal: CalendarInfo) {
        prefs.edit().putLong("calendarId", cal.id).apply()
        _state.update { it.copy(calendar = cal, pickingCalendar = false) }
        viewModelScope.launch(Dispatchers.IO) { repo.ensureSynced(cal) }
        MemoJobs.schedule(getApplication<Application>())
        refresh()
    }

    /** Back to the calendar picker, e.g. when the wrong calendar is showing. [keepCalendar] leaves it again. */
    fun changeCalendar() = _state.update { it.copy(pickingCalendar = true) }

    fun keepCalendar() = _state.update { it.copy(pickingCalendar = false) }

    private val schoolToken: String? get() = prefs.getString("schoolToken", null)

    /** Whether the parents' passcode has been entered on this phone. */
    val linked: Boolean get() = schoolToken != null

    /** Dinner favourites need the parents' token; without it the section just stays hidden. */
    private fun loadFavourites() {
        val t = schoolToken ?: return _state.update { it.copy(favourites = emptyList(), favouriteIngredients = emptyMap()) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { DinnerFavouritesClient().list(t) } }
            result.onSuccess { f ->
                _state.update { it.copy(favourites = f.favourites, favouriteIngredients = f.ingredients) }
            }.onFailure { e ->
                if (e is NeedsPasscode) prefs.edit().remove("schoolToken").apply()
            }
        }
    }

    // One at a time, so impatient taps don't save or add the same thing twice.
    private var favouriteJob: Job? = null
    private var ingredientsJob: Job? = null

    fun saveFavourite(meal: String) {
        val t = schoolToken ?: return _state.update { it.copy(message = "Enter the parents' passcode on the Lights tab to save favourites.") }
        val name = meal.trim()
        if (name.isEmpty() || favouriteJob?.isActive == true) return
        favouriteJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { DinnerFavouritesClient().add(t, name) } }
            result.onSuccess { f ->
                _state.update { it.copy(favourites = f.favourites, favouriteIngredients = f.ingredients, message = "Saved $name as a favourite") }
            }.onFailure { e ->
                if (e is NeedsPasscode) prefs.edit().remove("schoolToken").apply()
                _state.update { it.copy(message = e.message ?: "Couldn't save the favourite") }
            }
        }
    }

    fun addIngredientsToShopping(meal: String, items: List<String>) {
        val t = schoolToken ?: return _state.update { it.copy(message = "Enter the parents' passcode on the Lights tab to use the shopping list.") }
        if (items.isEmpty() || ingredientsJob?.isActive == true) return
        ingredientsJob = viewModelScope.launch {
            _state.update { it.copy(message = "Adding the ingredients…") }
            val result = withContext(Dispatchers.IO) {
                runCatching { val client = ShoppingClient(); items.forEach { client.add(t, it) } }
            }
            result.onSuccess {
                _state.update { it.copy(message = "Added ${items.size} ingredients for $meal to Shopping") }
            }.onFailure { e ->
                if (e is NeedsPasscode) prefs.edit().remove("schoolToken").apply()
                _state.update { it.copy(message = e.message ?: "Couldn't add the ingredients to Shopping") }
            }
        }
    }

    fun refresh() {
        loadFavourites()
        val cal = _state.value.calendar ?: return
        lastRefresh = System.currentTimeMillis()
        // Chores can be on both: old ones stay on Family until they are moved.
        val ids = listOfNotNull(cal.id, _state.value.choresCalendar?.id?.takeIf { it != cal.id })
        val today = LocalDate.now()
        val weekStart = today.with(DayOfWeek.MONDAY)
        // A newer refresh replaces one still running.
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val result = withContext(Dispatchers.IO) {
                runCatching { repo.load(ids, weekStart.minusDays(14), today.plusDays(14)) }
            }
            _state.update {
                it.copy(
                    loading = false,
                    items = result.getOrDefault(it.items),
                    // Keeps a "couldn't save" message: every save reloads, and that used to wipe it unseen.
                    error = it.error ?: if (result.isFailure) "Couldn't read the calendar. Try again in a moment." else null,
                )
            }
        }
    }

    /** For a tab change: reloads unless the calendar was only just loaded. */
    fun refreshIfStale() {
        if (refreshDue(lastRefresh, System.currentTimeMillis())) refresh()
    }

    private val writes = Mutex() // saves happen in the order they were tapped

    /** Saves to the calendar, then reloads. The job ends once the reloaded items are on screen. */
    private fun write(
        okText: String? = null, onSaved: () -> Unit = {}, onFailed: () -> Unit = {}, block: (CalendarInfo) -> Unit,
    ): Job = viewModelScope.launch {
        val cal = _state.value.calendar ?: return@launch
        val result = writes.withLock { withContext(Dispatchers.IO) { runCatching { block(cal) } } }
        if (result.isSuccess) {
            onSaved()
            if (okText != null) _state.update { it.copy(message = okText) }
        } else {
            onFailed()
            _state.update { it.copy(error = "Couldn't save that to the calendar. Try again.") }
        }
        refresh()
        while (refreshJob?.isActive == true) refreshJob?.join()
    }

    // Chores still being saved. A second tap on one would act on its old copy,
    // which can leave a repeating chore with two entries for the same day.
    private val toggling = mutableSetOf<String>()

    fun toggleChore(item: Item) {
        if (!toggling.add(item.key)) return
        val me = _state.value.me
        val done = !item.done
        // Flip it on screen straight away; the calendar write follows.
        fun show(chore: Item) = _state.update { s -> s.copy(items = s.items.map { if (it.key == item.key) chore else it }) }
        show(withChoreDone(item, done, me))
        val okText = doneTodayText(_state.value.items, item.key, LocalDate.now())
        // The reload would normally put it back, but that can fail as well.
        write(okText, onFailed = { show(item) }) { repo.setChoreDone(it, item, done, me) }.invokeOnCompletion { toggling -= item.key }
    }

    fun addChore(date: LocalDate, title: String, forWho: String?, everyDays: Int? = null) {
        val me = _state.value.me
        write { repo.addChore(_state.value.choresCalendar ?: it, date, title, forWho, me, everyDays) }
    }

    fun stopRepeating(item: Item) {
        write { repo.stopRepeating(it, item, LocalDate.now()) }
    }

    fun saveDinner(existing: Item?, date: LocalDate, time: LocalTime, meal: String, cook: String?) {
        write { putDinner(it, existing, date, time, meal, cook) }
    }

    private fun putDinner(cal: CalendarInfo, existing: Item?, date: LocalDate, time: LocalTime, meal: String, cook: String?) {
        if (existing == null) repo.addDinner(cal, date, time, meal, cook)
        else repo.updateDinner(cal, existing, date, time, meal, cook)
    }

    private var favouriteDinnerJob: Job? = null

    /** One tap on a favourite: [date]'s dinner becomes [meal], keeping its time and cook if it had one. */
    fun setFavouriteDinner(date: LocalDate, meal: String) {
        // Until the first tap is saved and read back, a second would add another dinner instead of changing it.
        if (favouriteDinnerJob?.isActive == true) return
        val existing = _state.value.items.firstOrNull { it.kind == Kind.DINNER && it.date == date }
        favouriteDinnerJob = write("Dinner on ${date.format(DAY_MEDIUM)} is $meal") {
            putDinner(it, existing, date, existing?.start?.toLocalTime() ?: DEFAULT_DINNER_TIME, meal, existing?.cook)
        }
    }

    private var memoJob: Job? = null

    /** [onSent] runs only once the memo is saved, so a failed one stays in the box. */
    fun sendMemo(body: String, to: String, onSent: () -> Unit) {
        if (memoJob?.isActive == true) return
        val me = _state.value.me
        memoJob = write("Sent to ${if (to == "Everyone") "everyone" else to}", onSent) { repo.sendMemo(it, body, me, to) }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    fun clearMessage() = _state.update { it.copy(message = null) }

    override fun onCleared() {
        if (observing) getApplication<Application>().contentResolver.unregisterContentObserver(observer)
    }
}
