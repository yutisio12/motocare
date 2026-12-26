package com.motocare.app.feature.reminder

import com.motocare.app.data.repository.SqlDelightMotorcycleRepository
import com.motocare.app.domain.model.MaintenanceComponent
import com.motocare.app.domain.model.ReminderStatus
import com.motocare.app.testsupport.DAY_MILLIS
import com.motocare.app.testsupport.TestEnv
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ReminderDetailViewModelTest {

    private lateinit var env: TestEnv
    private lateinit var motorcycles: SqlDelightMotorcycleRepository
    private lateinit var viewModel: ReminderDetailViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        env = TestEnv()
        motorcycles = SqlDelightMotorcycleRepository(env.database, env.queries, env.time)
        viewModel = ReminderDetailViewModel(motorcycles, env.time)
    }

    @After
    fun tearDown() {
        // Cancel the ViewModel's repository observation job. Main is intentionally left
        // installed for the next @Before: SQLDelight flow emissions resume from
        // Dispatchers.Default and would hit an unset Main dispatcher if reset right away.
        if (::viewModel.isInitialized) viewModel.viewModelScope.cancel()
    }

    private suspend fun seedEngineOil(): Pair<String, String> {
        val moto = motorcycles.createMotorcycle("Vario 160", "B 1234 XYZ", 10_000_000)
        val item = motorcycles.observeMaintenanceItems(moto.id).first()
            .first { it.component == MaintenanceComponent.ENGINE_OIL }
        return moto.id to item.id
    }

    @Test
    fun loadPopulatesSnapshotAndFormValues() = runTest {
        val (motoId, itemId) = seedEngineOil()
        env.time.advanceBy(21L * DAY_MILLIS) // 2026-12-22

        viewModel.onIntent(ReminderDetailIntent.Load(itemId))
        val state = viewModel.state.first { !it.loading && it.item != null }

        assertEquals(itemId, state.itemId)
        assertEquals(itemId, state.item!!.id)
        assertEquals(motoId, state.motorcycle!!.id)
        assertFalse(state.notFound)
        assertFalse(state.formDirty)
        assertFalse(state.saving)
        assertEquals("2026-12-01", state.dateText)
        assertEquals("10,000.0", state.lastKmText)
        assertEquals("2,000", state.limitKmText)
        assertEquals("2", state.limitMonthsText)
        assertNull(state.dateError)
        assertNull(state.generalError)
        assertNull(state.message)

        val snapshot = state.snapshot!!
        assertEquals(ReminderStatus.SAFE, snapshot.status)
        assertEquals(LocalDate(2027, 2, 1), snapshot.nextServiceDate)
        assertEquals(12_000.0, snapshot.nextServiceKm, 1e-9)
        assertEquals(2_000.0, snapshot.remainingKm, 1e-9)
        assertEquals(41, snapshot.remainingDays)
        assertEquals(10_000.0, snapshot.currentOdometerKm, 1e-9)
    }

    @Test
    fun loadUnknownItemMarksNotFound() = runTest {
        viewModel.onIntent(ReminderDetailIntent.Load("missing-item"))

        val state = viewModel.state.first { it.notFound }

        assertFalse(state.loading)
        assertEquals("missing-item", state.itemId)
        assertNull(state.item)
        assertNull(state.motorcycle)
        assertNull(state.snapshot)
    }

    @Test
    fun saveValidatesEveryFieldBeforeWriting() = runTest {
        val (_, itemId) = seedEngineOil()
        viewModel.onIntent(ReminderDetailIntent.Load(itemId))
        val loaded = viewModel.state.first { it.item != null }

        viewModel.onIntent(ReminderDetailIntent.DateChanged("2026-02-30"))
        viewModel.onIntent(ReminderDetailIntent.LastKmChanged("-5"))
        viewModel.onIntent(ReminderDetailIntent.LimitKmChanged("0"))
        viewModel.onIntent(ReminderDetailIntent.LimitMonthsChanged("abc"))
        assertTrue(viewModel.state.value.formDirty)

        viewModel.onIntent(ReminderDetailIntent.Save)

        val state = viewModel.state.value
        assertEquals("Use YYYY-MM-DD format (e.g. 2026-12-20)", state.dateError)
        assertEquals("Enter a non-negative odometer reading in km", state.lastKmError)
        assertEquals("Limit must be greater than 0 km", state.limitKmError)
        assertEquals("Enter a whole number of months", state.limitMonthsError)
        assertFalse(state.saving)
        // Nothing was saved.
        assertEquals(loaded.item, motorcycles.getMaintenanceItem(itemId))

        // Non-numeric values and over-large limits are also rejected.
        viewModel.onIntent(ReminderDetailIntent.DateChanged("2026-12-02"))
        viewModel.onIntent(ReminderDetailIntent.LastKmChanged("10,050.5"))
        viewModel.onIntent(ReminderDetailIntent.LimitKmChanged("1,000,001"))
        viewModel.onIntent(ReminderDetailIntent.LimitMonthsChanged("601"))
        viewModel.onIntent(ReminderDetailIntent.Save)

        val tooLarge = viewModel.state.value
        assertNull(tooLarge.dateError)
        assertNull(tooLarge.lastKmError)
        assertEquals("Limit is too large", tooLarge.limitKmError)
        assertEquals("Limit is too large", tooLarge.limitMonthsError)
        assertEquals(loaded.item, motorcycles.getMaintenanceItem(itemId))

        viewModel.onIntent(ReminderDetailIntent.LimitKmChanged("lots"))
        viewModel.onIntent(ReminderDetailIntent.LimitMonthsChanged("two"))
        viewModel.onIntent(ReminderDetailIntent.Save)
        assertEquals("Enter a whole number of km", viewModel.state.value.limitKmError)
        assertEquals("Enter a whole number of months", viewModel.state.value.limitMonthsError)
        assertEquals(loaded.item, motorcycles.getMaintenanceItem(itemId))
    }

    @Test
    fun validSavePersistsSettingsAndRecomputesSnapshot() = runTest {
        val (_, itemId) = seedEngineOil()
        env.time.advanceBy(21L * DAY_MILLIS) // 2026-12-22
        viewModel.onIntent(ReminderDetailIntent.Load(itemId))
        viewModel.state.first { it.item != null }

        viewModel.onIntent(ReminderDetailIntent.DateChanged("2026-12-15"))
        viewModel.onIntent(ReminderDetailIntent.LastKmChanged("10,250.5"))
        viewModel.onIntent(ReminderDetailIntent.LimitKmChanged("2500"))
        viewModel.onIntent(ReminderDetailIntent.LimitMonthsChanged("3"))
        viewModel.onIntent(ReminderDetailIntent.Save)

        val state = viewModel.state.first { it.message == "Reminder settings saved" }
        assertFalse(state.saving)
        assertFalse(state.formDirty)
        assertNull(state.generalError)
        assertNull(state.dateError)
        assertNull(state.lastKmError)
        assertNull(state.limitKmError)
        assertNull(state.limitMonthsError)

        val stored = motorcycles.getMaintenanceItem(itemId)!!
        assertEquals(LocalDate(2026, 12, 15), stored.lastServiceDate)
        assertEquals(10_250.5, stored.lastServiceKm, 1e-9)
        assertEquals(2_500, stored.limitKm)
        assertEquals(3, stored.limitMonths)
        assertEquals(LocalDate(2026, 12, 15), stored.fallbackLastServiceDate)
        assertEquals(10_250.5, stored.fallbackLastServiceKm, 1e-9)

        // next = 10,250.5 + 2,500 km = 12,750.5 km; date = 2026-12-15 + 3 months = 2027-03-15.
        val snapshot = state.snapshot!!
        assertEquals(12_750.5, snapshot.nextServiceKm, 1e-9)
        assertEquals(LocalDate(2027, 3, 15), snapshot.nextServiceDate)
        assertEquals(2_750.5, snapshot.remainingKm, 1e-9)
        assertEquals(83, snapshot.remainingDays)
        assertEquals(ReminderStatus.SAFE, snapshot.status)

        assertEquals("2026-12-15", state.dateText)
        assertEquals("10,250.5", state.lastKmText)
        assertEquals("2,500", state.limitKmText)
        assertEquals("3", state.limitMonthsText)

        // Message can be dismissed without clearing the form.
        viewModel.onIntent(ReminderDetailIntent.MessageShown)
        assertNull(viewModel.state.value.message)
        assertFalse(viewModel.state.value.formDirty)
        assertEquals("2026-12-15", viewModel.state.value.dateText)
    }

    @Test
    fun editingFieldsClearsPreviousErrors() = runTest {
        val (_, itemId) = seedEngineOil()
        viewModel.onIntent(ReminderDetailIntent.Load(itemId))
        viewModel.state.first { it.item != null }
        viewModel.onIntent(ReminderDetailIntent.Save)
        assertTrue(viewModel.state.value.dateError == null) // default date is valid
        viewModel.onIntent(ReminderDetailIntent.DateChanged("nope"))
        viewModel.onIntent(ReminderDetailIntent.Save)
        assertEquals("Use YYYY-MM-DD format (e.g. 2026-12-20)", viewModel.state.value.dateError)

        viewModel.onIntent(ReminderDetailIntent.DateChanged("2026-12-05"))
        val cleared = viewModel.state.value
        assertNull(cleared.dateError)
        assertNull(cleared.generalError)
        assertNull(cleared.message)
        assertTrue(cleared.formDirty)
    }
}
