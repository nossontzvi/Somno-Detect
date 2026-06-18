package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.ModelWeights
import com.example.data.SleepRepository
import com.example.data.SleepSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("SomnoDetect", appName)
  }

  @Test
  fun `verify database operations and repository logic`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = AppDatabase.getDatabase(context)
    val dao = db.sleepDao()
    val repo = SleepRepository(dao)

    // Verify initial weights can be fetched / auto-created
    val weights = repo.getWeights()
    assertNotNull(weights)
    assertEquals(1, weights.id)
    assertEquals(15.0f, weights.baseDelayMinutes, 0.01f)

    // Insert mock sessions count check
    repo.insertMockupSessionsIfEmpty()
    val count = dao.getSessionsCountSync()
    assertTrue(count > 0)

    val sessionsList = repo.allSessions.first()
    assertTrue(sessionsList.isNotEmpty())

    // Train/update model weights check
    val latest = sessionsList.first()
    repo.trainModelOnCorrection(
        sessionId = latest.id,
        actualBedtime = latest.screenOffTime + 10 * 60 * 1000L,
        actualWakeTime = latest.screenOnTime
    )

    val updatedWeights = repo.getWeights()
    assertTrue(updatedWeights.updateCount > 0)
    db.close()
  }
}
