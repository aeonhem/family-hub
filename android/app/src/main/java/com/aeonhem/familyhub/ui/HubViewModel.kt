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
import com.aeonhem.familyhub.data.NeedsPasscode
import com.aeonhem.familyhub.data.ShoppingClient
import com.aeonhem.familyhub.data.Weather
import com.aeonhem.familyhub.data.WeatherSource
import com.aeonhem.familyhub.notify.MemoJobs
import com.aeonhem.familyhub.notify.MemoPush
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

val FAMILY = listOf("Julian", "Sally", "Erlina")

data class HubState(
    val hasPermission: Boolean = false,
    val me: String? = null,
    val calendars: List<CalendarInfo> = emptyList(),
    val calendar: CalendarInfo? = null,
    val choresCalendar: CalendarInfo? = null, // "Family Chores"; null means chores go on [calendar]
    val items: List<Item> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val weather: Weather? = null,
    val weatherFailed: Boolean = false,
    val favourites: List<String> = emptyList(),
    val favouriteIngredients: Map<String, List<String>> = emptyMap(),
    val message: String? = null, // a short status for the snackbar, e.g. "Added 5 ingredients for Tacos to Shopping"
)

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
        prefs.edit().putString("me", name).apply()
        _state.update { it.copy(me = name) }
        MemoPush.register(getApplication<Application>())
    }

    fun chooseCalendar(cal: CalendarInfo) {
        prefs.edit().putLong("calendarId", cal.id).apply()
        _state.update { it.copy(calendar = cal) }
        viewModelScope.launch(Dispatchers.IO) { repo.ensureSynced(cal) }
        MemoJobs.schedule(getApplication<Application>())
        refresh()
    }

    /** Back to the calendar picker, e.g. when the wrong calendar is showing. */
    fun changeCalendar() {
        _state.update { it.copy(calendar = null) }
    }

    private val schoolToken: String? get() = prefs.getString("schoolToken", null)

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

    fun saveFavourite(meal: String) {
        val t = schoolToken ?: return _state.update { it.copy(message = "Enter the parents' passcode on the Lights tab to save favourites.") }
        val name = meal.trim()
        if (name.isEmpty()) return
        viewModelScope.launch {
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
        if (items.isEmpty()) return
        viewModelScope.launch {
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
                    error = result.exceptionOrNull()?.message,
                )
            }
        }
    }

    private fun write(block: (CalendarInfo) -> Unit) {
        val cal = _state.value.calendar ?: return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { block(cal) } }
            result.exceptionOrNull()?.let { e -> _state.update { it.copy(error = e.message) } }
            refresh()
        }
    }

    fun toggleChore(item: Item) {
        // Flip it on screen straight away; the calendar write follows.
        _state.update { s ->
            s.copy(items = s.items.map { if (it.key == item.key) it.copy(done = !item.done) else it })
        }
        write { repo.setChoreDone(it, item, !item.done, _state.value.me) }
    }

    fun addChore(date: LocalDate, title: String, forWho: String?, everyDays: Int? = null) =
        write { repo.addChore(_state.value.choresCalendar ?: it, date, title, forWho, _state.value.me, everyDays) }

    fun stopRepeating(item: Item) = write { repo.stopRepeating(it, item, LocalDate.now()) }

    fun saveDinner(existing: Item?, date: LocalDate, time: LocalTime, meal: String, cook: String?) = write {
        if (existing == null) repo.addDinner(it, date, time, meal, cook)
        else repo.updateDinner(it, existing, date, time, meal, cook)
    }

    fun sendMemo(body: String, to: String) = write { repo.sendMemo(it, body, _state.value.me, to) }

    fun clearError() = _state.update { it.copy(error = null) }

    fun clearMessage() = _state.update { it.copy(message = null) }

    override fun onCleared() {
        if (observing) getApplication<Application>().contentResolver.unregisterContentObserver(observer)
    }
}
