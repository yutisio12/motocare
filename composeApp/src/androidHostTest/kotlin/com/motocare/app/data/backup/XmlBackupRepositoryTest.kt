package com.motocare.app.data.backup

import com.motocare.app.data.repository.SqlDelightMotorcycleRepository
import com.motocare.app.data.repository.SqlDelightPreferencesRepository
import com.motocare.app.data.repository.SqlDelightServiceRepository
import com.motocare.app.data.repository.SqlDelightTripRepository
import com.motocare.app.data.repository.SETTING_SELECTED_MOTORCYCLE
import com.motocare.app.domain.model.MaintenanceComponent
import com.motocare.app.domain.model.TripPoint
import com.motocare.app.domain.repository.BackupCounts
import com.motocare.app.domain.repository.ReceiptAttachment
import com.motocare.app.domain.repository.ReceiptMetadata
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class XmlBackupRepositoryTest {

    private lateinit var env: TestEnv
    private lateinit var motorcycles: SqlDelightMotorcycleRepository
    private lateinit var trips: SqlDelightTripRepository
    private lateinit var services: SqlDelightServiceRepository
    private lateinit var preferences: SqlDelightPreferencesRepository
    private lateinit var backup: XmlBackupRepository

    private data class Seed(
        val motorcycleId: String,
        val engineOilItemId: String,
        val tripId: String,
        val recordId: String,
        val route: List<TripPoint>,
    )

    private val route = listOf(
        TripPoint(lat = -6.2, lng = 106.8, accuracyMeters = 6f, timestampMillis = 1_000, speedMps = 3.5f),
        TripPoint(lat = -6.201, lng = 106.801, accuracyMeters = 5f, timestampMillis = 2_000, speedMps = null),
    )

    @Before
    fun setUp() {
        env = TestEnv()
        motorcycles = SqlDelightMotorcycleRepository(env.database, env.queries, env.time)
        trips = SqlDelightTripRepository(env.database, env.queries, env.time)
        services = SqlDelightServiceRepository(env.database, env.queries, env.fileStore, env.time)
        preferences = SqlDelightPreferencesRepository(env.queries)
        backup = XmlBackupRepository(env.database, env.queries, env.time)
    }

    @After
    fun tearDown() {
        env.close()
    }

    private suspend fun seedFull(env: TestEnv = this.env): Seed {
        val motos = SqlDelightMotorcycleRepository(env.database, env.queries, env.time)
        val tripRepo = SqlDelightTripRepository(env.database, env.queries, env.time)
        val serviceRepo = SqlDelightServiceRepository(env.database, env.queries, env.fileStore, env.time)
        val moto = motos.createMotorcycle("Vario 160", "B 1234 XYZ", 10_000_000)
        env.time.advanceBy(21L * DAY_MILLIS) // 2026-12-22
        val engineOil = motos.observeMaintenanceItems(moto.id).first()
            .first { it.component == MaintenanceComponent.ENGINE_OIL }
        val trip = tripRepo.saveTrip(moto.id, 10_000, 70_000, 5_500, 0, route)
        val recordId = serviceRepo.saveServiceRecord(
            input = ServiceRecordInput(
                id = null,
                motorcycleId = moto.id,
                serviceDate = LocalDate(2026, 12, 20),
                odometerAtServiceMeters = 12_345_678,
                workshopName = "Bengkel Maju",
                serviceFee = 20_000,
                notes = "ganti oli",
                items = listOf(
                    ServiceItemInput(
                        id = null,
                        maintenanceItemId = engineOil.id,
                        component = MaintenanceComponent.ENGINE_OIL,
                        partName = "Oli Mesin",
                        quantity = 2,
                        unitPrice = 85_000,
                    ),
                ),
            ),
            newReceipt = ReceiptAttachment(byteArrayOf(1, 2, 3, 4, 5), "nota.jpg", 5),
        )
        return Seed(
            motorcycleId = moto.id,
            engineOilItemId = engineOil.id,
            tripId = trip.id,
            recordId = recordId,
            route = route,
        )
    }

    @Test
    fun exportParseImportRoundTripPreservesAllData() = runTest {
        val seed = seedFull()
        val export = backup.exportBackup()

        assertTrue(export.fileName.startsWith("motocare-backup-"), export.fileName)
        assertTrue(export.fileName.endsWith(".xml"), export.fileName)
        assertEquals(BackupCounts(1, 6, 1, 1, 1, 1), export.counts)
        assertTrue(export.xml.contains("motocare-backup"), export.xml.take(300))
        assertTrue(export.xml.contains("schemaVersion"), export.xml.take(300))
        assertTrue(export.xml.contains("engine_oil"))
        assertTrue(export.xml.contains("nota.jpg"))

        val parsed = backup.parseBackup(export.fileName, export.xml).getOrThrow()
        assertEquals(export.fileName, parsed.fileName)
        assertEquals(export.counts, parsed.counts)
        assertEquals(1, parsed.backup.schemaVersion)
        assertEquals(env.time.nowMillis(), parsed.backup.exportedAtMillis)

        val data = parsed.backup
        assertEquals(1, data.motorcycles.size)
        with(data.motorcycles.single()) {
            assertEquals(seed.motorcycleId, id)
            assertEquals("Vario 160", name)
            assertEquals("B 1234 XYZ", plateNumber)
            assertEquals(10_005_500, currentOdometerMeters)
        }
        assertEquals(6, data.maintenanceItems.size)
        val exportedEngine = data.maintenanceItems.first { it.component == MaintenanceComponent.ENGINE_OIL }
        assertEquals(seed.engineOilItemId, exportedEngine.id)
        assertEquals(LocalDate(2026, 12, 20), exportedEngine.lastServiceDate)
        assertEquals(12_345.7, exportedEngine.lastServiceKm, 1e-9)
        assertEquals(LocalDate(2026, 12, 1), exportedEngine.fallbackLastServiceDate)
        assertEquals(10_000.0, exportedEngine.fallbackLastServiceKm, 1e-9)
        assertEquals(2_000, exportedEngine.limitKm)
        assertEquals(2, exportedEngine.limitMonths)

        val exportedTrip = data.trips.single()
        assertEquals(seed.tripId, exportedTrip.id)
        assertEquals(10_000, exportedTrip.startedAtMillis)
        assertEquals(70_000, exportedTrip.endedAtMillis)
        assertEquals(5_500, exportedTrip.distanceMeters)
        assertEquals(10_000_000, exportedTrip.startOdometerMeters)
        assertEquals(10_005_500, exportedTrip.endOdometerMeters)
        assertEquals(route, exportedTrip.route)

        val exportedRecord = data.serviceRecords.single()
        assertEquals(seed.recordId, exportedRecord.id)
        assertEquals(LocalDate(2026, 12, 20), exportedRecord.serviceDate)
        assertEquals(12_345_678, exportedRecord.odometerAtServiceMeters)
        assertEquals("Bengkel Maju", exportedRecord.workshopName)
        assertEquals(20_000, exportedRecord.serviceFee)
        assertEquals("ganti oli", exportedRecord.notes)
        val exportedItem = exportedRecord.items.single()
        assertEquals(seed.engineOilItemId, exportedItem.maintenanceItemId)
        assertEquals(MaintenanceComponent.ENGINE_OIL, exportedItem.component)
        assertEquals("Oli Mesin", exportedItem.partName)
        assertEquals(2, exportedItem.quantity)
        assertEquals(85_000, exportedItem.unitPrice)

        val exportedReceipt = data.receipts.single()
        assertEquals(seed.recordId, exportedReceipt.recordId)
        assertEquals("nota.jpg", exportedReceipt.fileName)
        assertEquals(5, exportedReceipt.sizeBytes)
        assertNull(exportedReceipt.objectKey)

        // Import into a fresh database.
        val target = TestEnv()
        try {
            val targetBackup = XmlBackupRepository(target.database, target.queries, target.time)
            val counts = targetBackup.importBackup(data)
            assertEquals(export.counts, counts)

            val targetMotos = SqlDelightMotorcycleRepository(target.database, target.queries, target.time)
            val targetTrips = SqlDelightTripRepository(target.database, target.queries, target.time)
            val targetServices = SqlDelightServiceRepository(target.database, target.queries, target.fileStore, target.time)

            assertEquals(
                data.motorcycles,
                targetMotos.observeMotorcycles().first(),
            )
            val importedItems = targetMotos.observeMaintenanceItems(seed.motorcycleId).first()
            assertEquals(6, importedItems.size)
            assertEquals(data.maintenanceItems.toSet(), importedItems.toSet())

            val importedTrip = targetTrips.getTrip(seed.tripId)!!
            assertEquals(data.trips.single(), importedTrip)

            val importedRecord = targetServices.getRecordWithItems(seed.recordId)!!
            assertEquals(data.serviceRecords.single(), importedRecord)

            assertEquals(1, target.queries.selectAllReceipts().executeAsList().size)
            val receiptRow = targetServices.getReceipt(seed.recordId)!!
            assertEquals("nota.jpg", receiptRow.fileName)
            assertEquals(5, receiptRow.sizeBytes)
            assertNull(receiptRow.localPath)
            // XML carries metadata only: receipts without local bytes are treated as already uploaded.
            assertEquals("UPLOADED", target.queries.selectAllReceipts().executeAsList().single().upload_state)
            assertEquals(target.time.nowMillis(), receiptRow.uploadedAtMillis)

            assertEquals(seed.motorcycleId, target.queries.selectSetting(SETTING_SELECTED_MOTORCYCLE).executeAsOneOrNull())

            // Imported rows are dirty so the next sync pushes them to the account.
            assertEquals(1, target.queries.selectDirtyMotorcycles().executeAsList().size)
            assertEquals(6, target.queries.selectDirtyMaintenance().executeAsList().size)
            assertEquals(1, target.queries.selectDirtyTrips().executeAsList().size)
            assertEquals(1, target.queries.selectDirtyRecords().executeAsList().size)
            assertEquals(1, target.queries.selectDirtyRecordItems().executeAsList().size)
        } finally {
            target.close()
        }
    }

    @Test
    fun exportExcludesSoftDeletedRowsAndImportReplacesExistingData() = runTest {
        val seed = seedFull()
        // Extra motorcycle that gets deleted.
        val doomed = motorcycles.createMotorcycle("Doomed", "B 9 Z", 1_000)
        motorcycles.deleteMotorcycle(doomed.id)
        trips.deleteTrip(seed.tripId)
        services.deleteServiceRecord(seed.recordId)

        val export = backup.exportBackup()
        assertEquals(BackupCounts(1, 6, 0, 0, 0, 0), export.counts)
        val xml = export.xml
        assertTrue(!xml.contains("Doomed"), "deleted motorcycle leaked into export")
        assertTrue(!xml.contains(seed.tripId), "deleted trip leaked into export")
        assertTrue(!xml.contains(seed.recordId), "deleted record leaked into export")
        assertTrue(!xml.contains("nota.jpg"), "deleted receipt leaked into export")

        val parsed = backup.parseBackup(export.fileName, export.xml).getOrThrow()
        assertEquals(export.counts, parsed.counts)
        assertTrue(parsed.backup.trips.isEmpty())
        assertTrue(parsed.backup.serviceRecords.isEmpty())
        assertTrue(parsed.backup.receipts.isEmpty())
        // The deleted motorcycle's six items are gone; the active motorcycle keeps six.
        assertEquals(6, parsed.backup.maintenanceItems.size)
        assertEquals(1, parsed.backup.motorcycles.size)
        assertEquals(LocalDate(2026, 12, 1), parsed.backup.maintenanceItems.first { it.component == MaintenanceComponent.ENGINE_OIL }.lastServiceDate)
        assertEquals(10_000.0, parsed.backup.maintenanceItems.first { it.component == MaintenanceComponent.ENGINE_OIL }.lastServiceKm, 1e-9)

        // Import replaces existing data in the target rather than merging.
        val target = TestEnv()
        try {
            val targetMotos = SqlDelightMotorcycleRepository(target.database, target.queries, target.time)
            val existing = targetMotos.createMotorcycle("Existing", "B 7 X", 0)
            val targetBackup = XmlBackupRepository(target.database, target.queries, target.time)

            val counts = targetBackup.importBackup(parsed.backup)
            assertEquals(export.counts, counts)
            assertEquals(listOf(seed.motorcycleId), targetMotos.observeMotorcycles().first().map { it.id })
            assertEquals(0, target.queries.selectAllTrips().executeAsList().size)
            assertEquals(0, target.queries.selectAllRecords().executeAsList().size)
            assertEquals(0, target.queries.selectAllReceipts().executeAsList().size)
            assertNull(target.queries.selectMotorcycleById(existing.id).executeAsOneOrNull())
            assertEquals(seed.motorcycleId, target.queries.selectSetting(SETTING_SELECTED_MOTORCYCLE).executeAsOne())
        } finally {
            target.close()
        }
    }

    @Test
    fun parseRejectsEmptyMalformedAndUnsupportedVersions() = runTest {
        val empty = backup.parseBackup("e.xml", "   ")
        assertTrue(empty.isFailure)
        assertTrue(empty.exceptionOrNull()!!.message.orEmpty().contains("empty"))

        val malformed = backup.parseBackup("x.xml", "<motocare-backup><broken>")
        assertTrue(malformed.isFailure)
        assertTrue(
            malformed.exceptionOrNull()!!.message.orEmpty().contains("Not a valid MotoCare backup file"),
            malformed.exceptionOrNull()!!.message,
        )

        val seed = seedFull()
        val export = backup.exportBackup()
        val versionTwo = Regex("(<schemaVersion>\\s*)1(\\s*</schemaVersion>)").replace(export.xml) {
            it.groupValues[1] + "2" + it.groupValues[2]
        }
        assertTrue(versionTwo != export.xml, "test setup failed to bump schemaVersion")
        val unsupported = backup.parseBackup("v2.xml", versionTwo)
        assertTrue(unsupported.isFailure)
        val versionMessage = unsupported.exceptionOrNull()!!.message.orEmpty()
        assertTrue(versionMessage.contains("Unsupported backup version 2"), versionMessage)
        assertTrue(versionMessage.contains("supports version 1"), versionMessage)

        // Unrelated XML that happens to parse as XML but is the wrong root element.
        val wrongRoot = backup.parseBackup("x.xml", "<other><schemaVersion>1</schemaVersion></other>")
        assertTrue(wrongRoot.isFailure)

        // Ensure the valid export still round-trips after the mutation-check above.
        assertNotNull(backup.parseBackup(export.fileName, export.xml).getOrNull())
        assertNotNull(seed)
    }

    @Test
    fun parseRejectsSemanticallyInvalidBackups() = runTest {
        val moto = motorcycles.createMotorcycle("Solo", "B 1 A", 5_000_000)
        val valid = backup.exportBackup()

        // Unknown component key.
        val badComponent = valid.xml.replace("engine_oil", "flux_capacitor")
        val componentResult = backup.parseBackup("c.xml", badComponent)
        assertTrue(componentResult.isFailure)
        assertTrue(
            componentResult.exceptionOrNull()!!.message.orEmpty().contains("Unknown component key 'flux_capacitor'"),
            componentResult.exceptionOrNull()!!.message,
        )

        // Invalid calendar date.
        val badDate = Regex("<lastServiceDate>([^<]*)</lastServiceDate>").replace(valid.xml) {
            "<lastServiceDate>2026-02-30</lastServiceDate>"
        }
        assertTrue(badDate != valid.xml, "test setup failed to find lastServiceDate element")
        val dateResult = backup.parseBackup("d.xml", badDate)
        assertTrue(dateResult.isFailure)
        assertTrue(
            dateResult.exceptionOrNull()!!.message.orEmpty().contains("invalid last service date"),
            dateResult.exceptionOrNull()!!.message,
        )

        // Maintenance item referencing a motorcycle that is not in the backup.
        val badReference = valid.xml.replace(
            "<motorcycleId>${moto.id}</motorcycleId>",
            "<motorcycleId>ghost-motorcycle</motorcycleId>",
        )
        assertTrue(badReference != valid.xml, "test setup failed to find motorcycleId element")
        val refResult = backup.parseBackup("r.xml", badReference)
        assertTrue(refResult.isFailure)
        assertTrue(
            refResult.exceptionOrNull()!!.message.orEmpty().contains("references an unknown motorcycle"),
            refResult.exceptionOrNull()!!.message,
        )

        // Negative odometer on the motorcycle.
        val badOdometer = valid.xml.replace(
            "<currentOdometerM>5000000</currentOdometerM>",
            "<currentOdometerM>-1</currentOdometerM>",
        )
        assertTrue(badOdometer != valid.xml, "test setup failed to find currentOdometerM element")
        val odoResult = backup.parseBackup("o.xml", badOdometer)
        assertTrue(odoResult.isFailure)
        assertTrue(
            odoResult.exceptionOrNull()!!.message.orEmpty().contains("negative odometer"),
            odoResult.exceptionOrNull()!!.message,
        )

        // Nothing was mutated in the local database by the failed parses.
        assertEquals(listOf(moto.id), motorcycles.observeMotorcycles().first().map { it.id })
        assertEquals(6, env.queries.selectAllMaintenance().executeAsList().size)
    }

    @Test
    fun importWithRestoredLocalReceiptsMarksPendingAndClearsRemoteKey() = runTest {
        val seed = seedFull()
        services.setReceiptUploaded(seed.recordId, "receipts/user-1/${seed.recordId}.jpg")

        val export = backup.exportBackup()
        val parsed = backup.parseBackup(export.fileName, export.xml).getOrThrow()
        // Cloud uploads persist the object key on the record and in receipt metadata.
        assertEquals(
            "receipts/user-1/${seed.recordId}.jpg",
            parsed.backup.serviceRecords.single().receiptImageKey,
        )
        assertEquals(
            "receipts/user-1/${seed.recordId}.jpg",
            parsed.backup.receipts.single().objectKey,
        )

        val restoredPath = "/restored/receipts/${seed.recordId}.jpg"
        val merged = parsed.backup.copy(
            receipts = parsed.backup.receipts.map { it.copy(localPath = restoredPath) },
        )

        val target = TestEnv()
        try {
            val targetBackup = XmlBackupRepository(target.database, target.queries, target.time)
            val counts = targetBackup.importBackup(merged)
            assertEquals(BackupCounts(1, 6, 1, 1, 1, 1), counts)

            val receiptRow = target.queries.selectAllReceipts().executeAsList().single()
            assertEquals(seed.recordId, receiptRow.record_id)
            assertEquals(restoredPath, receiptRow.local_path)
            assertEquals("nota.jpg", receiptRow.file_name)
            assertEquals(5, receiptRow.size_bytes)
            assertEquals("PENDING", receiptRow.upload_state)
            assertNull(receiptRow.uploaded_at)
            assertNull(receiptRow.last_error)

            // Local receipt bytes belong to the previous account: clear the key so upload re-runs.
            val recordRow = target.queries.selectAllRecords().executeAsList().single()
            assertNull(recordRow.receipt_image_key)
            assertEquals(1L, recordRow.dirty)
        } finally {
            target.close()
        }
    }

    @Test
    fun importPicksValidSelectedMotorcycle() = runTest {
        val seed = seedFull()
        val export = backup.exportBackup()
        val parsed = backup.parseBackup(export.fileName, export.xml).getOrThrow()

        val target = TestEnv()
        try {
            target.queries.upsertSetting(SETTING_SELECTED_MOTORCYCLE, "stale-id")
            val targetBackup = XmlBackupRepository(target.database, target.queries, target.time)
            targetBackup.importBackup(parsed.backup)
            assertEquals(seed.motorcycleId, target.queries.selectSetting(SETTING_SELECTED_MOTORCYCLE).executeAsOneOrNull())

            // Importing an empty backup clears the selection.
            val emptyBackup = parsed.backup.copy(
                motorcycles = emptyList(),
                maintenanceItems = emptyList(),
                trips = emptyList(),
                serviceRecords = emptyList(),
                receipts = emptyList(),
            )
            val counts = targetBackup.importBackup(emptyBackup)
            assertEquals(BackupCounts(0, 0, 0, 0, 0, 0), counts)
            assertNull(target.queries.selectSetting(SETTING_SELECTED_MOTORCYCLE).executeAsOneOrNull())
            assertTrue(SqlDelightMotorcycleRepository(target.database, target.queries, target.time).observeMotorcycles().first().isEmpty())
        } finally {
            target.close()
        }
    }
}
