package com.motocare.app.data.repository

import com.motocare.app.domain.model.MaintenanceComponent
import com.motocare.app.domain.model.MaintenanceItem
import com.motocare.app.domain.model.ReceiptUploadState
import com.motocare.app.domain.model.TripPoint
import com.motocare.app.domain.repository.ReceiptAttachment
import com.motocare.app.domain.repository.ServiceItemInput
import com.motocare.app.domain.repository.ServiceRecordInput
import com.motocare.app.testsupport.DAY_MILLIS
import com.motocare.app.testsupport.TestEnv
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SqlDelightRepositoriesTest {

    private lateinit var env: TestEnv
    private lateinit var motorcycles: SqlDelightMotorcycleRepository
    private lateinit var trips: SqlDelightTripRepository
    private lateinit var services: SqlDelightServiceRepository
    private lateinit var preferences: SqlDelightPreferencesRepository

    @Before
    fun setUp() {
        env = TestEnv()
        motorcycles = SqlDelightMotorcycleRepository(env.database, env.queries, env.time)
        trips = SqlDelightTripRepository(env.database, env.queries, env.time)
        services = SqlDelightServiceRepository(env.database, env.queries, env.fileStore, env.time)
        preferences = SqlDelightPreferencesRepository(env.queries)
    }

    @After
    fun tearDown() {
        env.close()
    }

    private suspend fun itemByComponent(motoId: String, component: MaintenanceComponent): MaintenanceItem =
        motorcycles.observeMaintenanceItems(motoId).first().first { it.component == component }

    private fun serviceInput(
        motorcycleId: String,
        serviceDate: LocalDate = LocalDate(2026, 12, 20),
        odometerMeters: Long = 12_345_678,
        workshop: String = "Bengkel Maju",
        fee: Long = 20_000,
        notes: String = "ganti oli",
        items: List<ServiceItemInput> = emptyList(),
        id: String? = null,
    ) = ServiceRecordInput(
        id = id,
        motorcycleId = motorcycleId,
        serviceDate = serviceDate,
        odometerAtServiceMeters = odometerMeters,
        workshopName = workshop,
        serviceFee = fee,
        notes = notes,
        items = items,
    )

    private fun engineOilInput(maintenanceItemId: String, quantity: Int = 2, unitPrice: Long = 85_000, id: String? = null) =
        ServiceItemInput(
            id = id,
            maintenanceItemId = maintenanceItemId,
            component = MaintenanceComponent.ENGINE_OIL,
            partName = "Oli Mesin",
            quantity = quantity,
            unitPrice = unitPrice,
        )

    // ------------------------------------------------------------------ motorcycles

    @Test
    fun createMotorcycleSeedsSixItemsWithDefaultRulesAndBaseline() = runTest {
        val moto = motorcycles.createMotorcycle("  Vario 160 ", "b 1234 xyz", 12_345_000)

        assertEquals("Vario 160", moto.name)
        assertEquals("B 1234 XYZ", moto.plateNumber)
        assertEquals(12_345_000, moto.currentOdometerMeters)
        assertEquals(env.time.nowMillis(), moto.createdAtMillis)
        assertEquals(env.time.nowMillis(), moto.updatedAtMillis)

        val items = motorcycles.observeMaintenanceItems(moto.id).first()
        assertEquals(6, items.size)

        val expected = listOf(
            Triple(MaintenanceComponent.ENGINE_OIL, 2_000, 2),
            Triple(MaintenanceComponent.CVT_OIL, 8_000, 8),
            Triple(MaintenanceComponent.THROTTLE_BODY, 8_000, 6),
            Triple(MaintenanceComponent.RADIATOR_COOLANT, 12_000, 12),
            Triple(MaintenanceComponent.V_BELT, 12_000, 12),
            Triple(MaintenanceComponent.TIRES, 20_000, 24),
        )
        // Creation order drives display order.
        assertEquals(expected.map { it.first }, items.map { it.component })
        items.zip(expected).forEach { (item, spec) ->
            assertEquals(spec.second, item.limitKm, "limitKm for ${item.component}")
            assertEquals(spec.third, item.limitMonths, "limitMonths for ${item.component}")
            assertEquals(LocalDate(2026, 12, 1), item.lastServiceDate)
            assertEquals(12_345.0, item.lastServiceKm, 1e-9)
            assertEquals(LocalDate(2026, 12, 1), item.fallbackLastServiceDate)
            assertEquals(12_345.0, item.fallbackLastServiceKm, 1e-9)
            assertEquals(moto.id, item.motorcycleId)
        }

        assertEquals(moto.id, preferences.getSelectedMotorcycleId())
        assertEquals(listOf(moto), motorcycles.observeMotorcycles().first())
        assertEquals(moto, motorcycles.observeMotorcycle(moto.id).first())
        assertEquals(moto, motorcycles.getMotorcycle(moto.id))
        assertEquals(6, motorcycles.getAllActiveMaintenanceItems().size)
        assertEquals(6, motorcycles.observeAllMaintenanceItems().first().size)
        assertEquals(
            items.first(),
            motorcycles.observeMaintenanceItem(items.first().id).first(),
        )
        assertEquals(items.first(), motorcycles.getMaintenanceItem(items.first().id))
    }

    @Test
    fun secondMotorcycleKeepsExistingSelection() = runTest {
        val first = motorcycles.createMotorcycle("First", "B 1 A", 0)
        val second = motorcycles.createMotorcycle("Second", "B 2 B", 1_000)

        assertEquals(first.id, preferences.getSelectedMotorcycleId())
        assertEquals(listOf(first.id, second.id), motorcycles.observeMotorcycles().first().map { it.id })

        // Deleting the selected motorcycle selects the remaining active one.
        motorcycles.deleteMotorcycle(first.id)
        assertEquals(second.id, preferences.getSelectedMotorcycleId())
        assertEquals(listOf(second.id), motorcycles.observeMotorcycles().first().map { it.id })
        assertTrue(motorcycles.observeMaintenanceItems(first.id).first().isEmpty())

        // Cascades soft-delete to the deleted motorcycle's data, keeping tombstones.
        motorcycles.deleteMotorcycle(second.id)
        assertNull(preferences.getSelectedMotorcycleId())
        assertTrue(motorcycles.observeMotorcycles().first().isEmpty())
        assertEquals(12, env.queries.selectAllMaintenance().executeAsList().count { it.deleted_at != null })
    }

    @Test
    fun createMotorcycleRejectsInvalidInputWithoutWriting() = runTest {
        assertFailsWith<IllegalArgumentException> { motorcycles.createMotorcycle("  ", "B 1 A", 0) }
        assertFailsWith<IllegalArgumentException> { motorcycles.createMotorcycle("Moto", "", 0) }
        assertFailsWith<IllegalArgumentException> { motorcycles.createMotorcycle("Moto", "B 1 A", -1) }

        assertTrue(motorcycles.observeMotorcycles().first().isEmpty())
        assertEquals(0, env.queries.selectAllMaintenance().executeAsList().size)
        assertNull(preferences.getSelectedMotorcycleId())
    }

    @Test
    fun updateDetailsAndOdometerPersist() = runTest {
        val moto = motorcycles.createMotorcycle("Beat", "B 1 A", 5_000_000)

        env.time.advanceBy(DAY_MILLIS)
        motorcycles.updateMotorcycleDetails(moto.id, "  Beat Street ", "b 9 z")
        motorcycles.updateOdometer(moto.id, 5_500_000)

        val updated = motorcycles.getMotorcycle(moto.id)!!
        assertEquals("Beat Street", updated.name)
        assertEquals("B 9 Z", updated.plateNumber)
        assertEquals(5_500_000, updated.currentOdometerMeters)
        assertEquals(updated.createdAtMillis + DAY_MILLIS, updated.updatedAtMillis)

        assertFailsWith<IllegalArgumentException> { motorcycles.updateOdometer(moto.id, -1) }
        assertFailsWith<IllegalArgumentException> { motorcycles.updateMotorcycleDetails(moto.id, "", "B 1 A") }
        assertFailsWith<IllegalArgumentException> { motorcycles.updateMotorcycleDetails(moto.id, "Beat", "  ") }
        assertEquals(5_500_000, motorcycles.getMotorcycle(moto.id)!!.currentOdometerMeters)
    }

    @Test
    fun updateMaintenanceSettingsReplacesBaselineAndFallback() = runTest {
        val moto = motorcycles.createMotorcycle("Beat", "B 1 A", 5_000_000)
        val engineOil = itemByComponent(moto.id, MaintenanceComponent.ENGINE_OIL)
        env.time.advanceBy(DAY_MILLIS)

        motorcycles.updateMaintenanceSettings(
            itemId = engineOil.id,
            lastServiceDate = LocalDate(2026, 11, 20),
            lastServiceKm = 4_750.25,
            limitKm = 2_500,
            limitMonths = 3,
        )

        val updated = motorcycles.getMaintenanceItem(engineOil.id)!!
        assertEquals(LocalDate(2026, 11, 20), updated.lastServiceDate)
        assertEquals(4_750.25, updated.lastServiceKm, 1e-9)
        assertEquals(LocalDate(2026, 11, 20), updated.fallbackLastServiceDate)
        assertEquals(4_750.25, updated.fallbackLastServiceKm, 1e-9)
        assertEquals(2_500, updated.limitKm)
        assertEquals(3, updated.limitMonths)
        assertEquals(env.time.nowMillis(), updated.updatedAtMillis)

        assertFailsWith<IllegalArgumentException> {
            motorcycles.updateMaintenanceSettings(engineOil.id, LocalDate(2026, 11, 20), -1.0, 2_500, 3)
        }
        assertFailsWith<IllegalArgumentException> {
            motorcycles.updateMaintenanceSettings(engineOil.id, LocalDate(2026, 11, 20), 10.0, 0, 3)
        }
        assertFailsWith<IllegalArgumentException> {
            motorcycles.updateMaintenanceSettings(engineOil.id, LocalDate(2026, 11, 20), 10.0, 2_500, 0)
        }
        assertFailsWith<IllegalArgumentException> {
            motorcycles.updateMaintenanceSettings(engineOil.id, LocalDate(2026, 11, 20), 10.0, 1_000_001, 3)
        }
        assertFailsWith<IllegalArgumentException> {
            motorcycles.updateMaintenanceSettings(engineOil.id, LocalDate(2026, 11, 20), 10.0, 2_500, 601)
        }
        // Failed validations left the stored values untouched.
        assertEquals(2_500, motorcycles.getMaintenanceItem(engineOil.id)!!.limitKm)
    }

    @Test
    fun preferencesRoundTripAndClear() = runTest {
        assertNull(preferences.getSetting("missing"))
        preferences.setSetting("k", "v")
        assertEquals("v", preferences.getSetting("k"))
        assertEquals("v", preferences.observeSetting("k").first())
        preferences.setSetting("k", "v2")
        assertEquals("v2", preferences.observeSetting("k").first())
        preferences.setSetting("k", null)
        assertNull(preferences.getSetting("k"))
        assertNull(preferences.observeSetting("k").first())

        preferences.setSelectedMotorcycleId("moto-1")
        assertEquals("moto-1", preferences.observeSelectedMotorcycleId().first())
        preferences.setSelectedMotorcycleId(null)
        assertNull(preferences.getSelectedMotorcycleId())
    }

    // ------------------------------------------------------------------------ trips

    @Test
    fun saveTripAddsDistanceToOdometerAndStoresRoute() = runTest {
        val moto = motorcycles.createMotorcycle("NMAX", "B 1 A", 10_000_000)
        val route = listOf(
            TripPoint(lat = -6.2, lng = 106.8, accuracyMeters = 6f, timestampMillis = 1_000),
            TripPoint(lat = -6.201, lng = 106.801, accuracyMeters = 5f, timestampMillis = 2_000, speedMps = 12.5f),
        )

        val trip = trips.saveTrip(
            motorcycleId = moto.id,
            startedAtMillis = 1_000,
            endedAtMillis = 61_000,
            distanceMeters = 5_432,
            startOdometerMeters = 999, // ignored: the stored motorcycle odometer is authoritative
            route = route,
        )

        assertEquals(10_000_000, trip.startOdometerMeters)
        assertEquals(10_005_432, trip.endOdometerMeters)
        assertEquals(60_000, trip.durationMillis)
        assertEquals(10_005_432, motorcycles.getMotorcycle(moto.id)!!.currentOdometerMeters)

        val stored = trips.getTrip(trip.id)!!
        assertEquals(route, stored.route)
        assertEquals(5_432, stored.distanceMeters)
        assertEquals(trip.id, trips.observeLastTrip(moto.id).first()!!.id)
        assertEquals(listOf(trip.id), trips.observeTrips(moto.id).first().map { it.id })

        // The trip row and the odometer update are both marked dirty for sync.
        assertEquals(1, env.queries.selectDirtyTrips().executeAsList().size)
        assertEquals(1, env.queries.selectDirtyMotorcycles().executeAsList().size)
    }

    @Test
    fun saveTripValidatesInputs() = runTest {
        val moto = motorcycles.createMotorcycle("NMAX", "B 1 A", 10_000_000)

        assertFailsWith<IllegalArgumentException> {
            trips.saveTrip(moto.id, 1_000, 2_000, -1, 0, emptyList())
        }
        assertFailsWith<IllegalArgumentException> {
            trips.saveTrip(moto.id, 2_000, 1_000, 100, 0, emptyList())
        }
        assertFailsWith<IllegalStateException> {
            trips.saveTrip("missing", 1_000, 2_000, 100, 0, emptyList())
        }
        // Nothing was written by the failed calls.
        assertEquals(10_000_000, motorcycles.getMotorcycle(moto.id)!!.currentOdometerMeters)
        assertTrue(trips.observeTrips(moto.id).first().isEmpty())
    }

    @Test
    fun deleteTripRevertsOdometerOnceAndLeavesTombstone() = runTest {
        val moto = motorcycles.createMotorcycle("NMAX", "B 1 A", 10_000_000)
        val trip = trips.saveTrip(moto.id, 1_000, 2_000, 5_500, 0, emptyList())
        assertEquals(10_005_500, motorcycles.getMotorcycle(moto.id)!!.currentOdometerMeters)

        env.time.advanceBy(DAY_MILLIS)
        trips.deleteTrip(trip.id)

        assertEquals(10_000_000, motorcycles.getMotorcycle(moto.id)!!.currentOdometerMeters)
        assertTrue(trips.observeTrips(moto.id).first().isEmpty())
        assertNull(trips.observeLastTrip(moto.id).first())
        // Tombstone is kept for sync.
        val row = env.queries.selectTripById(trip.id).executeAsOne()
        assertNotNull(row.deleted_at)
        assertEquals(1L, row.dirty)

        // Deleting again (or deleting an unknown id) does not subtract twice.
        trips.deleteTrip(trip.id)
        trips.deleteTrip("missing")
        assertEquals(10_000_000, motorcycles.getMotorcycle(moto.id)!!.currentOdometerMeters)
    }

    @Test
    fun deleteTripNeverMakesOdometerNegative() = runTest {
        val moto = motorcycles.createMotorcycle("NMAX", "B 1 A", 1_000)
        val trip = trips.saveTrip(moto.id, 1_000, 2_000, 5_500, 0, emptyList())
        assertEquals(6_500, motorcycles.getMotorcycle(moto.id)!!.currentOdometerMeters)
        // User manually lowered the odometer below the trip distance.
        motorcycles.updateOdometer(moto.id, 2_000)

        trips.deleteTrip(trip.id)

        assertEquals(0, motorcycles.getMotorcycle(moto.id)!!.currentOdometerMeters)
    }

    // --------------------------------------------------------------------- services

    @Test
    fun saveServiceRecordReconcilesLinkedBaselineAndTotals() = runTest {
        val moto = motorcycles.createMotorcycle("Vario 160", "B 1234 XYZ", 10_000_000)
        env.time.advanceBy(21L * DAY_MILLIS) // 2026-12-22
        val engineOil = itemByComponent(moto.id, MaintenanceComponent.ENGINE_OIL)

        val recordId = services.saveServiceRecord(
            serviceInput(
                motorcycleId = moto.id,
                workshop = "  Bengkel Maju ",
                notes = "  ganti oli ",
                items = listOf(engineOilInput(engineOil.id)),
            ),
        )

        val record = services.getRecordWithItems(recordId)!!
        assertEquals(moto.id, record.motorcycleId)
        assertEquals(LocalDate(2026, 12, 20), record.serviceDate)
        assertEquals(12_345_678, record.odometerAtServiceMeters)
        assertEquals("Bengkel Maju", record.workshopName)
        assertEquals("ganti oli", record.notes)
        assertEquals(20_000, record.serviceFee)
        assertEquals(1, record.items.size)
        val item = record.items.single()
        assertEquals(MaintenanceComponent.ENGINE_OIL, item.component)
        assertEquals("Oli Mesin", item.partName)
        assertEquals(2, item.quantity)
        assertEquals(85_000, item.unitPrice)
        assertEquals(170_000, item.subtotal)
        assertEquals(170_000, record.totalPartsCost)
        assertEquals(190_000, record.grandTotal)
        assertNull(record.receiptImageKey)

        val recorded = services.observeRecords(moto.id).first()
        assertEquals(listOf(recordId), recorded.map { it.id })
        assertEquals(1, recorded.single().items.size)
        assertEquals(190_000, recorded.single().grandTotal)

        // Linked baseline = service date/km (rounded to 0.1 km), newer than creation fallback.
        val updatedEngineOil = itemByComponent(moto.id, MaintenanceComponent.ENGINE_OIL)
        assertEquals(LocalDate(2026, 12, 20), updatedEngineOil.lastServiceDate)
        assertEquals(12_345.7, updatedEngineOil.lastServiceKm, 1e-9)
        assertEquals(LocalDate(2026, 12, 1), updatedEngineOil.fallbackLastServiceDate)
        assertEquals(10_000.0, updatedEngineOil.fallbackLastServiceKm, 1e-9)

        // Unlinked components keep their baseline.
        val tires = itemByComponent(moto.id, MaintenanceComponent.TIRES)
        assertEquals(LocalDate(2026, 12, 1), tires.lastServiceDate)
        assertEquals(10_000.0, tires.lastServiceKm, 1e-9)
    }

    @Test
    fun backdatedServiceRecordDoesNotMoveBaselineBehindFallback() = runTest {
        val moto = motorcycles.createMotorcycle("Vario 160", "B 1234 XYZ", 10_000_000)
        env.time.advanceBy(21L * DAY_MILLIS)
        val engineOil = itemByComponent(moto.id, MaintenanceComponent.ENGINE_OIL)

        services.saveServiceRecord(
            serviceInput(
                motorcycleId = moto.id,
                serviceDate = LocalDate(2026, 11, 15),
                odometerMeters = 9_500_000,
                fee = 10_000,
                items = listOf(engineOilInput(engineOil.id, quantity = 1, unitPrice = 50_000)),
            ),
        )

        val unchanged = itemByComponent(moto.id, MaintenanceComponent.ENGINE_OIL)
        assertEquals(LocalDate(2026, 12, 1), unchanged.lastServiceDate)
        assertEquals(10_000.0, unchanged.lastServiceKm, 1e-9)
    }

    @Test
    fun editingAndDeletingServiceRecordReconcilesBaseline() = runTest {
        val moto = motorcycles.createMotorcycle("Vario 160", "B 1234 XYZ", 10_000_000)
        env.time.advanceBy(21L * DAY_MILLIS)
        val engineOil = itemByComponent(moto.id, MaintenanceComponent.ENGINE_OIL)

        val recordId = services.saveServiceRecord(
            serviceInput(
                motorcycleId = moto.id,
                fee = 20_000,
                items = listOf(engineOilInput(engineOil.id)),
            ),
        )
        val originalItem = services.getRecordWithItems(recordId)!!.items.single()

        // Edit: change date, odometer, workshop, fee, item quantity/price (same item id).
        env.time.advanceBy(DAY_MILLIS)
        services.saveServiceRecord(
            serviceInput(
                id = recordId,
                motorcycleId = moto.id,
                serviceDate = LocalDate(2026, 12, 15),
                odometerMeters = 11_000_000,
                workshop = "Bengkel B",
                fee = 30_000,
                notes = "updated",
                items = listOf(engineOilInput(engineOil.id, quantity = 1, unitPrice = 90_000, id = originalItem.id)),
            ),
        )

        val edited = services.getRecordWithItems(recordId)!!
        assertEquals(LocalDate(2026, 12, 15), edited.serviceDate)
        assertEquals(11_000_000, edited.odometerAtServiceMeters)
        assertEquals("Bengkel B", edited.workshopName)
        assertEquals(30_000, edited.serviceFee)
        assertEquals("updated", edited.notes)
        assertEquals(originalItem.id, edited.items.single().id)
        assertEquals(1, edited.items.single().quantity)
        assertEquals(90_000, edited.items.single().unitPrice)
        assertEquals(120_000, edited.grandTotal)
        assertEquals(1, env.queries.selectAllRecordItems().executeAsList().count { it.deleted_at == null })
        assertEquals(1, services.observeRecords(moto.id).first().size)
        assertEquals(1, env.queries.selectAllRecords().executeAsList().size)

        // Baseline follows the edited record (still newer than the 2026-12-01 fallback).
        val afterEdit = itemByComponent(moto.id, MaintenanceComponent.ENGINE_OIL)
        assertEquals(LocalDate(2026, 12, 15), afterEdit.lastServiceDate)
        assertEquals(11_000.0, afterEdit.lastServiceKm, 1e-9)

        // Delete -> baseline reverts to the manual fallback.
        services.deleteServiceRecord(recordId)
        assertNull(services.getRecordWithItems(recordId))
        assertTrue(services.observeRecords(moto.id).first().isEmpty())
        assertEquals(0, env.queries.selectItemsByRecord(recordId).executeAsList().size)
        val afterDelete = itemByComponent(moto.id, MaintenanceComponent.ENGINE_OIL)
        assertEquals(LocalDate(2026, 12, 1), afterDelete.lastServiceDate)
        assertEquals(10_000.0, afterDelete.lastServiceKm, 1e-9)
        // Soft-deleted for sync, not physically removed.
        assertEquals(1, env.queries.selectAllRecords().executeAsList().size)
        assertNotNull(env.queries.selectRecordById(recordId).executeAsOne().deleted_at)

        // Deleting again is idempotent.
        services.deleteServiceRecord(recordId)
        assertEquals(LocalDate(2026, 12, 1), itemByComponent(moto.id, MaintenanceComponent.ENGINE_OIL).lastServiceDate)
    }

    @Test
    fun removingLinkedPartFromRecordDropsOnlyThatBaseline() = runTest {
        val moto = motorcycles.createMotorcycle("Vario 160", "B 1234 XYZ", 10_000_000)
        env.time.advanceBy(21L * DAY_MILLIS)
        val engineOil = itemByComponent(moto.id, MaintenanceComponent.ENGINE_OIL)
        val vBelt = itemByComponent(moto.id, MaintenanceComponent.V_BELT)

        val recordId = services.saveServiceRecord(
            serviceInput(
                motorcycleId = moto.id,
                odometerMeters = 12_000_000,
                fee = 10_000,
                items = listOf(engineOilInput(engineOil.id, quantity = 1, unitPrice = 80_000)),
            ),
        )
        assertEquals(LocalDate(2026, 12, 20), itemByComponent(moto.id, MaintenanceComponent.ENGINE_OIL).lastServiceDate)
        assertEquals(LocalDate(2026, 12, 1), itemByComponent(moto.id, MaintenanceComponent.V_BELT).lastServiceDate)

        // Drop ENGINE_OIL and link V_BELT instead.
        services.saveServiceRecord(
            serviceInput(
                id = recordId,
                motorcycleId = moto.id,
                odometerMeters = 12_000_000,
                fee = 10_000,
                items = listOf(
                    ServiceItemInput(
                        id = null,
                        maintenanceItemId = vBelt.id,
                        component = MaintenanceComponent.V_BELT,
                        partName = "Fan Belt (V-Belt)",
                        quantity = 1,
                        unitPrice = 120_000,
                    ),
                ),
            ),
        )

        val edited = services.getRecordWithItems(recordId)!!
        assertEquals(1, edited.items.size)
        assertEquals(MaintenanceComponent.V_BELT, edited.items.single().component)
        assertEquals("Fan Belt (V-Belt)", edited.items.single().partName)
        assertEquals(130_000, edited.grandTotal)
        assertEquals(LocalDate(2026, 12, 1), itemByComponent(moto.id, MaintenanceComponent.ENGINE_OIL).lastServiceDate)
        assertEquals(LocalDate(2026, 12, 20), itemByComponent(moto.id, MaintenanceComponent.V_BELT).lastServiceDate)
        assertEquals(12_000.0, itemByComponent(moto.id, MaintenanceComponent.V_BELT).lastServiceKm, 1e-9)
    }

    @Test
    fun saveServiceRecordValidatesInputWithoutWriting() = runTest {
        val moto = motorcycles.createMotorcycle("Vario 160", "B 1234 XYZ", 10_000_000)
        val other = motorcycles.createMotorcycle("Other", "B 2 B", 0)
        val engineOil = itemByComponent(moto.id, MaintenanceComponent.ENGINE_OIL)
        val foreignItem = itemByComponent(other.id, MaintenanceComponent.ENGINE_OIL)
        val missingId = "missing-maintenance-item"

        assertFailsWith<IllegalArgumentException> {
            services.saveServiceRecord(serviceInput(moto.id, workshop = "  "))
        }
        assertFailsWith<IllegalArgumentException> {
            services.saveServiceRecord(serviceInput(moto.id, fee = -1))
        }
        assertFailsWith<IllegalArgumentException> {
            services.saveServiceRecord(serviceInput(moto.id, odometerMeters = -1))
        }
        assertFailsWith<IllegalArgumentException> {
            services.saveServiceRecord(serviceInput(moto.id, fee = 0, items = emptyList()))
        }
        assertFailsWith<IllegalArgumentException> {
            services.saveServiceRecord(serviceInput(moto.id, items = listOf(engineOilInput(foreignItem.id))))
        }
        assertFailsWith<IllegalArgumentException> {
            services.saveServiceRecord(serviceInput(moto.id, items = listOf(engineOilInput(missingId))))
        }
        assertFailsWith<IllegalArgumentException> {
            services.saveServiceRecord(serviceInput(moto.id, items = listOf(engineOilInput(engineOil.id, quantity = 0))))
        }
        assertFailsWith<IllegalArgumentException> {
            services.saveServiceRecord(serviceInput(moto.id, items = listOf(engineOilInput(engineOil.id, unitPrice = -1))))
        }
        assertFailsWith<IllegalArgumentException> {
            services.saveServiceRecord(serviceInput("missing-motorcycle", fee = 10_000))
        }

        assertTrue(services.observeRecords(moto.id).first().isEmpty())
        assertTrue(env.queries.selectAllRecords().executeAsList().isEmpty())
        assertTrue(env.queries.selectAllRecordItems().executeAsList().isEmpty())
        assertTrue(env.queries.selectAllReceipts().executeAsList().isEmpty())
        assertTrue(env.fileStore.files.isEmpty())
    }

    @Test
    fun receiptLifecycleUploadFailureRemovalAndDelete() = runTest {
        val moto = motorcycles.createMotorcycle("Vario 160", "B 1234 XYZ", 10_000_000)
        val bytes = byteArrayOf(1, 2, 3, 4, 5)
        val input = serviceInput(moto.id, serviceDate = LocalDate(2026, 12, 1), odometerMeters = 10_000_000, notes = "")

        val recordId = services.saveServiceRecord(
            input,
            newReceipt = ReceiptAttachment(bytes = bytes, fileName = "nota.jpg", sizeBytes = bytes.size.toLong()),
        )

        val path = env.fileStore.files.keys.single()
        assertEquals(bytes.toList(), env.fileStore.files.getValue(path).toList())
        val receipt = services.getReceipt(recordId)!!
        assertEquals(recordId, receipt.recordId)
        assertEquals(path, receipt.localPath)
        assertEquals("nota.jpg", receipt.fileName)
        assertEquals(5, receipt.sizeBytes)
        assertEquals(ReceiptUploadState.PENDING, receipt.uploadState)
        assertNull(receipt.lastError)
        assertNull(receipt.uploadedAtMillis)
        assertEquals(setOf(recordId), services.observeReceiptRecordIds().first())
        assertEquals(receipt, services.observeReceipt(recordId).first())
        assertNull(services.getRecordWithItems(recordId)!!.receiptImageKey)

        env.time.advanceBy(1_000)
        services.setReceiptUploaded(recordId, "receipts/user-1/$recordId.jpg")
        val uploaded = services.getReceipt(recordId)!!
        assertEquals(ReceiptUploadState.UPLOADED, uploaded.uploadState)
        assertNull(uploaded.lastError)
        assertEquals(env.time.nowMillis(), uploaded.uploadedAtMillis)
        assertEquals("receipts/user-1/$recordId.jpg", services.getRecordWithItems(recordId)!!.receiptImageKey)

        services.markReceiptUploadFailed(recordId, "network down")
        val failed = services.getReceipt(recordId)!!
        assertEquals(ReceiptUploadState.FAILED, failed.uploadState)
        assertEquals("network down", failed.lastError)
        // The local receipt file is still available for the next retry.
        assertTrue(env.fileStore.files.containsKey(path))

        // Saving the edit with removeReceipt deletes the local file and clears the key.
        env.time.advanceBy(1_000)
        services.saveServiceRecord(input.copy(id = recordId), removeReceipt = true)
        assertNull(services.getReceipt(recordId))
        assertNull(services.getRecordWithItems(recordId)!!.receiptImageKey)
        assertTrue(env.fileStore.files.isEmpty())
        assertTrue(services.observeReceiptRecordIds().first().isEmpty())

        // A new receipt on an existing record is stored as PENDING.
        services.saveServiceRecord(
            input.copy(id = recordId),
            newReceipt = ReceiptAttachment(byteArrayOf(9, 9), "nota2.jpg", 2),
        )
        val second = services.getReceipt(recordId)!!
        assertEquals(ReceiptUploadState.PENDING, second.uploadState)
        assertEquals("nota2.jpg", second.fileName)
        assertEquals(1, env.fileStore.files.size)

        // Deleting the record removes the receipt metadata and local file, keeping the record tombstone.
        services.deleteServiceRecord(recordId)
        assertNull(services.getReceipt(recordId))
        assertNull(services.getRecordWithItems(recordId))
        assertTrue(env.fileStore.files.isEmpty())
        assertTrue(services.observeReceiptRecordIds().first().isEmpty())
        assertNotNull(env.queries.selectRecordById(recordId).executeAsOne().deleted_at)
    }
}
