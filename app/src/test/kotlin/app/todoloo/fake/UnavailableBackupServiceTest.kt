package app.todoloo.fake

import app.todoloo.domain.BackupException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream

class UnavailableBackupServiceTest {

    @Test
    fun `the stand-in inspects nothing and says why, like its import`() = runBlocking {
        val service = UnavailableBackupService()
        val messages = listOf<suspend () -> Unit>(
            { service.inspect(ByteArrayInputStream(ByteArray(0))) },
            { service.importFrom(ByteArrayInputStream(ByteArray(0))) },
        ).map { call ->
            try {
                call()
                fail("accepted")
                ""
            } catch (e: BackupException) {
                e.message
            }
        }
        assertEquals(listOf("Backup is not available without the database."), messages.distinct())
    }
}
