package com.motocare.app.data.remote

import com.motocare.app.data.backup.XmlBackupRepository
import com.motocare.app.data.repository.SqlDelightMotorcycleRepository
import com.motocare.app.data.repository.SqlDelightServiceRepository
import com.motocare.app.domain.model.MaintenanceComponent
import com.motocare.app.domain.model.ReceiptUploadState
import com.motocare.app.domain.repository.BackupCounts
import com.motocare.app.domain.repository.DriveStatus
import com.motocare.app.domain.repository.ReceiptAttachment
import com.motocare.app.domain.repository.ServiceItemInput
import com.motocare.app.domain.repository.ServiceRecordInput
import com.motocare.app.platform.DriveConnector
import com.motocare.app.testsupport.DAY_MILLIS
import com.motocare.app.testsupport.TestEnv
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KtorDriveRepositoryTest {

    private class FakeDriveConnector(
        var connected: Boolean = true,
        var token: String? = "token-1",
    ) : DriveConnector {
        var clearedCount = 0
        override suspend fun currentStatus(): DriveStatus =
            DriveStatus(connected = connected, accountLabel = if (connected) "rider@example.com" else null)

        override suspend fun getAccessToken(): String? = token

        override suspend fun clearConnection() {
            connected = false
            token = null
            clearedCount++
        }
    }

    private class FakeDriveBackend {
        val json = Json {
            encodeDefaults = true
            explicitNulls = false
        }
        val folders = mutableMapOf<Pair<String, String>, String>()
        val files = mutableMapOf<String, DriveFileDto>()
        val fileBytes = mutableMapOf<String, ByteArray>()
        var unauthorized = false
        var nextId = 0
        val requests = mutableListOf<String>()

        fun addFolder(name: String, parent: String, id: String) {
            folders[name to parent] = id
        }

        fun addFile(
            id: String,
            name: String,
            mimeType: String,
            parent: String,
            bytes: ByteArray,
            createdTime: String = "2026-12-21T10:00:00.000Z",
        ) {
            files[id] = DriveFileDto(
                id = id,
                name = name,
                mimeType = mimeType,
                parents = listOf(parent),
                createdTime = createdTime,
            )
            fileBytes[id] = bytes
        }
    }

    private lateinit var sourceEnv: TestEnv
    private lateinit var connector: FakeDriveConnector
    private lateinit var backend: FakeDriveBackend
    private lateinit var engine: MockEngine
    private lateinit var client: HttpClient

    @Before
    fun setUp() {
        sourceEnv = TestEnv()
        connector = FakeDriveConnector()
        backend = FakeDriveBackend()
        backend.addFolder("MotoCare Backups", "root", "folder-root")
        backend.addFolder("receipts", "folder-root", "folder-receipts")
        engine = MockEngine { request -> handleDriveRequest(request) }
        client = HttpClient(engine)
    }

    @After
    fun tearDown() {
        client.close()
        sourceEnv.close()
    }

    private val folderMime = "application/vnd.google-apps.folder"

    private suspend fun io.ktor.client.engine.mock.MockRequestHandleScope.handleDriveRequest(
        request: io.ktor.client.request.HttpRequestData,
    ): io.ktor.client.request.HttpResponseData {
        val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
        val path = request.url.encodedPath
        val method = request.method
        val q = request.url.parameters["q"].orEmpty()
        backend.requests += "${method.value} $path?$q"

        if (backend.unauthorized) {
            return respond("Unauthorized", HttpStatusCode.Unauthorized, headersOf(HttpHeaders.ContentType, "text/plain"))
        }

        return when {
            method == HttpMethod.Get && path == "/drive/v3/files" -> {
                val matched: List<DriveFileDto> = when {
                    q.contains("mimeType = 'application/vnd.google-apps.folder'") -> {
                        val name = Regex("name = '([^']+)'").find(q)?.groupValues?.get(1)
                        val parent = Regex("'([^']+)' in parents").find(q)?.groupValues?.get(1)
                        val id = backend.folders[name to parent]
                        if (id != null) {
                            listOf(
                                DriveFileDto(
                                    id = id,
                                    name = name.orEmpty(),
                                    mimeType = folderMime,
                                    parents = listOfNotNull(parent),
                                    createdTime = "2026-12-01T00:00:00.000Z",
                                ),
                            )
                        } else {
                            emptyList()
                        }
                    }
                    q.contains("name contains 'motocare-backup-'") -> {
                        val parent = Regex("'([^']+)' in parents").find(q)?.groupValues?.get(1)
                        backend.files.values.filter {
                            it.name.contains("motocare-backup-") && it.name.endsWith(".xml") &&
                                (parent == null || parent in it.parents)
                        }
                    }
                    else -> {
                        val name = Regex("name = '([^']+)'").find(q)?.groupValues?.get(1)
                        val parent = Regex("'([^']+)' in parents").find(q)?.groupValues?.get(1)
                        backend.files.values.filter {
                            it.name == name && (parent == null || parent in it.parents)
                        }
                    }
                }
                respond(backend.json.encodeToString(DriveFileListDto(matched)), HttpStatusCode.OK, jsonHeaders)
            }

            method == HttpMethod.Get && path.startsWith("/drive/v3/files/") -> {
                val id = path.substringAfterLast('/')
                val bytes = backend.fileBytes[id]
                    ?: return respond("Not found", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "text/plain"))
                respond(bytes, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/octet-stream"))
            }

            method == HttpMethod.Post && path == "/upload/drive/v3/files" -> {
                val body = request.body.toByteArray()
                val contentType = request.body.contentType?.toString().orEmpty()
                val filePart = extractMultipartFile(body, contentType)
                val uploadedName = filePart?.first?.takeIf { it.isNotBlank() }
                    ?: "upload-${backend.nextId}"
                val uploadedBytes = filePart?.second ?: ByteArray(0)
                val id = "upload-${++backend.nextId}"
                val parent = Regex("\"parents\"\\s*:\\s*\\[\"([^\"]+)\"]")
                    .find(body.copyOf(minOf(body.size, 512)).toString(Charsets.ISO_8859_1))
                    ?.groupValues?.get(1)
                    .orEmpty()
                val dto = DriveFileDto(
                    id = id,
                    name = uploadedName,
                    mimeType = if (uploadedName.endsWith(".jpg")) "image/jpeg" else "application/xml",
                    size = uploadedBytes.size.toString(),
                    createdTime = "2026-12-22T01:00:00.000Z",
                    parents = if (parent.isNotBlank()) listOf(parent) else emptyList(),
                )
                backend.files[id] = dto
                backend.fileBytes[id] = uploadedBytes
                respond(backend.json.encodeToString(dto), HttpStatusCode.OK, jsonHeaders)
            }

            method == HttpMethod.Patch && path.startsWith("/upload/drive/v3/files/") -> {
                val id = path.substringAfterLast('/')
                val bytes = request.body.toByteArray()
                backend.fileBytes[id] = bytes
                val dto = backend.files[id] ?: DriveFileDto(id = id)
                respond(backend.json.encodeToString(dto), HttpStatusCode.OK, jsonHeaders)
            }

            else -> respond("Unhandled ${method.value} $path", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "text/plain"))
        }
    }

    /** Extracts the binary "file" part (filename + bytes) from a multipart/form-data body. */
    private fun extractMultipartFile(body: ByteArray, contentType: String): Pair<String, ByteArray>? {
        val boundary = Regex("boundary=([^;]+)").find(contentType)?.groupValues?.get(1)?.trim().orEmpty()
        if (boundary.isEmpty()) return null
        val text = body.toString(Charsets.ISO_8859_1)
        val fileMarker = text.indexOf("name=\"file\"")
        if (fileMarker < 0) return null
        val headerEnd = text.indexOf("\r\n\r\n", fileMarker)
        if (headerEnd < 0) return null
        val headers = text.substring(fileMarker, headerEnd)
        val fileName = Regex("filename=\"([^\"]*)\"").find(headers)?.groupValues?.get(1)?.replace("\"", "").orEmpty()
        val contentStart = headerEnd + 4
        val contentEnd = text.indexOf("\r\n--$boundary", contentStart)
        if (contentEnd < 0) return null
        val bytes = body.copyOfRange(contentStart, contentEnd)
        return fileName to bytes
    }

    private fun newBackupRepo(env: TestEnv) = XmlBackupRepository(env.database, env.queries, env.time)

    private fun newRepo(
        env: TestEnv,
        backupRepo: XmlBackupRepository,
        connector: DriveConnector = this.connector,
    ) = KtorDriveRepository(
        rawClient = client,
        connector = connector,
        backupRepository = backupRepo,
        queries = env.queries,
        fileStore = env.fileStore,
        time = env.time,
        folderName = "MotoCare Backups",
    )

    private suspend fun seedRecordWithReceipt(env: TestEnv): String {
        val motorcycles = SqlDelightMotorcycleRepository(env.database, env.queries, env.time)
        val services = SqlDelightServiceRepository(env.database, env.queries, env.fileStore, env.time)
        val moto = motorcycles.createMotorcycle("Vario 160", "B 1234 XYZ", 10_000_000)
        env.time.advanceBy(21L * DAY_MILLIS)
        val engineOil = motorcycles.observeMaintenanceItems(moto.id).first()
            .first { it.component == MaintenanceComponent.ENGINE_OIL }
        return services.saveServiceRecord(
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
    }

    // ----------------------------------------------------------------------- backup

    @Test
    fun backupNowUploadsXmlAndReceiptToDrive() = runTest {
        val recordId = seedRecordWithReceipt(sourceEnv)
        val repo = newRepo(sourceEnv, newBackupRepo(sourceEnv))

        val result = repo.backupNow().getOrThrow()

        assertEquals(BackupCounts(1, 6, 0, 1, 1, 1), result.counts)
        assertEquals(result.counts.receipts, result.receiptsUploaded)
        assertEquals(2, backend.files.size, backend.files.keys.toString())

        val backupFile = backend.files.values.first { it.name.startsWith("motocare-backup-") && it.name.endsWith(".xml") }
        assertEquals(listOf("folder-root"), backupFile.parents)
        val xmlText = backend.fileBytes.getValue(backupFile.id).decodeToString()
        assertTrue(xmlText.startsWith("<motocare-backup"), xmlText.take(80))
        assertTrue(xmlText.contains("<schemaVersion>1</schemaVersion>"), xmlText.take(300))
        val parsed = newBackupRepo(sourceEnv).parseBackup(backupFile.name, xmlText).getOrThrow()
        assertEquals(result.counts, parsed.counts)
        assertEquals(recordId, parsed.backup.serviceRecords.single().id)
        assertEquals("nota.jpg", parsed.backup.receipts.single().fileName)

        val receiptFile = backend.files.values.first { it.name == "receipt_$recordId.jpg" }
        assertEquals(listOf("folder-receipts"), receiptFile.parents)
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), backend.fileBytes.getValue(receiptFile.id))

        // Two uploads and three folder lookups (root folder, receipts folder, receipt file lookup).
        assertTrue(backend.requests.any { it.startsWith("POST /upload/drive/v3/files") })
    }

    @Test
    fun backupNowRequiresConnectionAndValidToken() = runTest {
        seedRecordWithReceipt(sourceEnv)
        val repo = newRepo(sourceEnv, newBackupRepo(sourceEnv))

        val disconnected = FakeDriveConnector(connected = false, token = null)
        val disconnectedResult = newRepo(sourceEnv, newBackupRepo(sourceEnv), disconnected).backupNow()
        assertTrue(disconnectedResult.isFailure)
        assertTrue(disconnectedResult.exceptionOrNull()!!.message.orEmpty().contains("Connect Google Drive first"))

        val expired = FakeDriveConnector(connected = true, token = null)
        val expiredResult = newRepo(sourceEnv, newBackupRepo(sourceEnv), expired).backupNow()
        assertTrue(expiredResult.isFailure)
        assertTrue(expiredResult.exceptionOrNull()!!.message.orEmpty().contains("Google Drive session expired"))

        // No Drive calls were made for either failure.
        assertTrue(backend.requests.isEmpty(), backend.requests.toString())
        assertTrue(backend.files.isEmpty())
        assertNotNull(repo)
    }

    @Test
    fun backupNowClearsConnectionOnUnauthorizedResponse() = runTest {
        seedRecordWithReceipt(sourceEnv)
        backend.unauthorized = true
        val repo = newRepo(sourceEnv, newBackupRepo(sourceEnv))

        val result = repo.backupNow()

        assertTrue(result.isFailure)
        assertTrue(
            result.exceptionOrNull()!!.message.orEmpty().contains("authorization expired"),
            result.exceptionOrNull()!!.message,
        )
        assertEquals(1, connector.clearedCount)
        assertTrue(!connector.connected)
        assertTrue(backend.files.isEmpty())
    }

    @Test
    fun backupNowReusesExistingRemoteReceiptFile() = runTest {
        val recordId = seedRecordWithReceipt(sourceEnv)
        // A previous backup already uploaded this receipt.
        backend.addFile(
            id = "existing-receipt",
            name = "receipt_$recordId.jpg",
            mimeType = "image/jpeg",
            parent = "folder-receipts",
            bytes = byteArrayOf(9, 9, 9),
        )
        val repo = newRepo(sourceEnv, newBackupRepo(sourceEnv))

        val result = repo.backupNow().getOrThrow()

        assertEquals(1, result.receiptsUploaded)
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), backend.fileBytes.getValue("existing-receipt"))
        // No new receipt file was created; only the XML backup plus the pre-existing receipt exist.
        assertEquals(2, backend.files.size)
        assertTrue(backend.files.values.none { it.id.startsWith("upload-") && it.name.startsWith("receipt_") })
        assertTrue(backend.requests.any { it.startsWith("PATCH /upload/drive/v3/files/existing-receipt") })
    }

    // ---------------------------------------------------------------------- restore

    @Test
    fun restoreNowDownloadsLatestBackupAndReceipts() = runTest {
        val recordId = seedRecordWithReceipt(sourceEnv)
        val export = newBackupRepo(sourceEnv).exportBackup()
        // An older, broken backup must be ignored in favour of the newest XML file.
        backend.addFile(
            id = "backup-old",
            name = "motocare-backup-20250101-010101.xml",
            mimeType = "application/xml",
            parent = "folder-root",
            bytes = "<broken".toByteArray(),
            createdTime = "2025-01-01T01:01:01.000Z",
        )
        backend.addFile(
            id = "backup-new",
            name = export.fileName,
            mimeType = "application/xml",
            parent = "folder-root",
            bytes = export.xml.toByteArray(),
            createdTime = "2026-12-22T01:00:00.000Z",
        )
        backend.addFile(
            id = "receipt-remote",
            name = "receipt_$recordId.jpg",
            mimeType = "image/jpeg",
            parent = "folder-receipts",
            bytes = byteArrayOf(1, 2, 3, 4, 5),
            createdTime = "2026-12-22T01:00:00.000Z",
        )

        val target = TestEnv()
        try {
            val repo = newRepo(target, newBackupRepo(target))
            val before = target.time.nowMillis()
            val result = repo.restoreNow().getOrThrow()

            assertEquals(BackupCounts(1, 6, 0, 1, 1, 1), result.counts)
            assertEquals(1, result.receiptsUploaded)

            val targetMotos = SqlDelightMotorcycleRepository(target.database, target.queries, target.time)
            val targetServices = SqlDelightServiceRepository(target.database, target.queries, target.fileStore, target.time)
            val moto = targetMotos.observeMotorcycles().first().single()
            assertEquals("Vario 160", moto.name)
            assertEquals(10_000_000, moto.currentOdometerMeters)
            assertEquals(6, targetMotos.observeMaintenanceItems(moto.id).first().size)

            val record = targetServices.getRecordWithItems(recordId)!!
            assertEquals("Bengkel Maju", record.workshopName)
            assertEquals(190_000, record.grandTotal)
            val receipt = targetServices.getReceipt(recordId)!!
            assertEquals("nota.jpg", receipt.fileName)
            assertEquals(5, receipt.sizeBytes)
            assertEquals(ReceiptUploadState.PENDING, receipt.uploadState)
            assertNull(receipt.uploadedAtMillis)
            val localPath = receipt.localPath
            assertNotNull(localPath)
            assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), target.fileStore.files.getValue(localPath))
            // Receipt bytes now live on this device and must be re-uploaded to the current account.
            assertNull(record.receiptImageKey)
            assertNull(target.queries.selectAllRecords().executeAsList().single().receipt_image_key)
            assertEquals(1L, target.queries.selectAllRecords().executeAsList().single().dirty)
            assertTrue(target.time.nowMillis() >= before)
            assertEquals(moto.id, target.queries.selectAllMotorcycles().executeAsList().single().id)
        } finally {
            target.close()
        }
    }

    @Test
    fun restoreNowWithoutRemoteReceiptFileUsesXmlMetadata() = runTest {
        val recordId = seedRecordWithReceipt(sourceEnv)
        // Simulate a receipt that was uploaded by the previous account: the XML carries the key.
        val services = SqlDelightServiceRepository(sourceEnv.database, sourceEnv.queries, sourceEnv.fileStore, sourceEnv.time)
        services.setReceiptUploaded(recordId, "receipts/user-1/$recordId.jpg")
        val export = newBackupRepo(sourceEnv).exportBackup()
        backend.addFile(
            id = "backup-new",
            name = export.fileName,
            mimeType = "application/xml",
            parent = "folder-root",
            bytes = export.xml.toByteArray(),
            createdTime = "2026-12-22T01:00:00.000Z",
        )
        // No receipts folder / file in Drive.
        backend.folders.remove("receipts" to "folder-root")

        val target = TestEnv()
        try {
            val repo = newRepo(target, newBackupRepo(target))
            val result = repo.restoreNow().getOrThrow()

            assertEquals(1, result.counts.receipts)
            assertEquals(0, result.receiptsUploaded)
            val record = SqlDelightServiceRepository(target.database, target.queries, target.fileStore, target.time)
                .getRecordWithItems(recordId)!!
            assertEquals("receipts/user-1/$recordId.jpg", record.receiptImageKey)
            val receipt = target.queries.selectAllReceipts().executeAsList().single()
            assertNull(receipt.local_path)
            assertEquals("nota.jpg", receipt.file_name)
            assertEquals("UPLOADED", receipt.upload_state)
        } finally {
            target.close()
        }
    }

    @Test
    fun restoreNowFailsCleanlyWhenNoBackupExists() = runTest {
        val target = TestEnv()
        try {
            val repo = newRepo(target, newBackupRepo(target))
            val result = repo.restoreNow()

            assertTrue(result.isFailure)
            assertTrue(
                result.exceptionOrNull()!!.message.orEmpty().contains("No MotoCare backup file was found in Google Drive"),
                result.exceptionOrNull()!!.message,
            )
            assertTrue(target.queries.selectAllMotorcycles().executeAsList().isEmpty())
            assertTrue(target.queries.selectAllMaintenance().executeAsList().isEmpty())
            assertEquals(0, connector.clearedCount)
        } finally {
            target.close()
        }
    }

    @Test
    fun restoreNowFailsOnInvalidRemoteBackupWithoutWipingLocalData() = runTest {
        val target = TestEnv()
        try {
            val localMotos = SqlDelightMotorcycleRepository(target.database, target.queries, target.time)
            localMotos.createMotorcycle("Local Bike", "B 5 L", 100_000)
            backend.addFile(
                id = "backup-bad",
                name = "motocare-backup-20261222-010000.xml",
                mimeType = "application/xml",
                parent = "folder-root",
                bytes = "<not-a-backup/>".toByteArray(),
                createdTime = "2026-12-22T01:00:00.000Z",
            )

            val repo = newRepo(target, newBackupRepo(target))
            val result = repo.restoreNow()

            assertTrue(result.isFailure)
            // Existing local data is untouched because parsing fails before import.
            assertEquals(listOf("Local Bike"), localMotos.observeMotorcycles().first().map { it.name })
            assertEquals(6, target.queries.selectAllMaintenance().executeAsList().size)
        } finally {
            target.close()
        }
    }

    @Test
    fun currentStatusAndClearConnectionDelegateToConnector() = runTest {
        val repo = newRepo(sourceEnv, newBackupRepo(sourceEnv))

        val status = repo.currentStatus()
        assertTrue(status.connected)
        assertEquals("rider@example.com", status.accountLabel)

        repo.clearConnection()
        assertEquals(1, connector.clearedCount)
        val cleared = repo.currentStatus()
        assertTrue(!cleared.connected)
        assertNull(cleared.accountLabel)
    }
}
