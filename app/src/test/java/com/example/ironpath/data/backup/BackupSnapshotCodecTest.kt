package com.example.ironpath.data.backup

import com.example.ironpath.data.local.entity.LoggedExercise
import com.example.ironpath.data.local.entity.LoggedSet
import com.example.ironpath.data.local.entity.PersonalRecord
import com.example.ironpath.data.local.entity.PlannedExercise
import com.example.ironpath.data.local.entity.PlannedWorkout
import com.example.ironpath.data.local.entity.WeeklyPlan
import com.example.ironpath.data.local.entity.WorkoutLog
import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupSnapshotCodecTest {
    @Test
    fun encode_isDeterministicAndRoundTripsEveryIncludedEntityType() {
        val bundle = representativeBundle()
        val reordered =
            bundle.copy(
                plannedWorkouts = bundle.plannedWorkouts.reversed(),
                plannedExercises = bundle.plannedExercises.reversed(),
            )
        val codec = BackupSnapshotCodec()

        val first = codec.encode(bundle)
        val second = codec.encode(reordered)
        val newerRevision = codec.encode(bundle.copy(localChangeRevision = 10))

        assertEquals(1, first.formatVersion)
        assertEquals(first.contentDigest, second.contentDigest)
        assertEquals(first.contentDigest, newerRevision.contentDigest)
        assertEquals(first.chunks.map { it.payload }, second.chunks.map { it.payload })
        assertNotEquals(first.chunks.map { it.payload }, newerRevision.chunks.map { it.payload })
        assertEquals(
            mapOf(
                "WeeklyPlan" to 1,
                "PlannedWorkout" to 2,
                "PlannedExercise" to 2,
                "WorkoutLog" to 1,
                "LoggedExercise" to 1,
                "LoggedSet" to 1,
                "PersonalRecord" to 1,
            ),
            first.entityCounts,
        )
        assertEquals(bundle, codec.decode(first))
    }

    @Test
    fun encode_usesBoundedChunksAndRejectsSnapshotsBeyondTheConfiguredLimit() {
        val bundle =
            representativeBundle()
                .copy(
                    personalRecords =
                        (1..6).map { index ->
                            record(
                                id = "record-$index",
                                exerciseName = "Exercise ${"x".repeat(100)} $index",
                                normalizedExerciseName =
                                    "exercise ${"x".repeat(100)} $index".lowercase(),
                                sourceWorkoutLogId = null,
                            )
                        }
                )

        val bounded = BackupSnapshotCodec(maxChunkBytes = 1_400, maxChunks = 6).encode(bundle)

        assertTrue(bounded.chunks.size in 2..6)
        assertTrue(bounded.chunks.all { it.encodedByteCount <= 1_400 })
        assertEquals(bounded.chunks.indices.toList(), bounded.chunks.map { it.index })
        assertThrows(BackupSnapshotTooLargeException::class.java) {
            BackupSnapshotCodec(maxChunkBytes = 1_400, maxChunks = 1).encode(bundle)
        }
    }

    @Test
    fun encode_fillsEachChunkToTheLastByteTheLimitAllows() {
        // Accented and Chinese names take more bytes than characters.
        val bundle =
            representativeBundle()
                .copy(
                    localChangeRevision = 12_345,
                    personalRecords =
                        (1..9).map { index ->
                            val name = "Développé 卧推 \"$index\""
                            record(
                                id = "record-$index",
                                exerciseName = name,
                                normalizedExerciseName = name.lowercase(),
                            )
                        },
                )
        val entities =
            BackupSnapshotCodec().encode(bundle).chunks.single().let {
                Json.parseToJsonElement(it.payload).jsonObject.getValue("entities").jsonArray
            }
        fun payload(index: Int, rows: List<JsonElement>) =
            """{"formatVersion":1,"localChangeRevision":12345,"chunkIndex":$index,""" +
                """"entities":${JsonArray(rows)}}"""
        fun bytes(value: String) = value.toByteArray(Charsets.UTF_8).size

        // Every limit near a boundary: one byte decides whether the next row still fits.
        for (limit in 700..1_500) {
            val expected = mutableListOf<List<JsonElement>>(emptyList())
            entities.forEach { row ->
                val candidate = expected.last() + row
                if (bytes(payload(expected.lastIndex, candidate)) <= limit) {
                    expected[expected.lastIndex] = candidate
                } else {
                    expected += listOf(row)
                }
            }
            val codec = BackupSnapshotCodec(maxChunkBytes = limit)
            if (expected.size > BackupSnapshotCodec.MAX_CHUNKS) {
                assertThrows(BackupSnapshotTooLargeException::class.java) { codec.encode(bundle) }
            } else {
                val encoded = codec.encode(bundle)
                assertEquals(expected.mapIndexed(::payload), encoded.chunks.map { it.payload })
                assertEquals(digest(JsonArray(entities).toString()), encoded.contentDigest)
            }
        }
    }

    @Test
    fun encode_rejectsARowThatCannotFitAnyChunk() {
        assertThrows(BackupSnapshotTooLargeException::class.java) {
            BackupSnapshotCodec(maxChunkBytes = 120).encode(representativeBundle())
        }
    }

    @Test
    fun decode_rejectsPayloadWhoseDigestNoLongerMatches() {
        val codec = BackupSnapshotCodec()
        val encoded = codec.encode(representativeBundle())
        val first = encoded.chunks.first()
        val tampered =
            encoded.copy(
                chunks =
                    listOf(first.copy(payload = first.payload.replace("Strength A", "Tampered"))) +
                        encoded.chunks.drop(1)
            )

        assertThrows(InvalidBackupSnapshotException::class.java) { codec.decode(tampered) }
    }

    @Test
    fun decode_rejectsWrongJsonFieldTypesEvenWhenIntegrityMetadataMatches() {
        val codec = BackupSnapshotCodec()
        val encoded = codec.encode(representativeBundle())
        val first = encoded.chunks.first()
        val payload = first.payload.replaceFirst("\"title\":\"Strength A\"", "\"title\":123")
        assertNotEquals(first.payload, payload)
        val chunks =
            listOf(
                first.copy(
                    payload = payload,
                    encodedByteCount = payload.toByteArray(Charsets.UTF_8).size,
                    digest = digest(payload),
                )
            ) + encoded.chunks.drop(1)
        val entities =
            chunks.flatMap { chunk ->
                Json.parseToJsonElement(chunk.payload).jsonObject.getValue("entities").jsonArray
            }
        val tampered =
            encoded.copy(
                chunks = chunks,
                encodedByteCount = chunks.sumOf { it.encodedByteCount },
                contentDigest = digest(JsonArray(entities).toString()),
            )

        assertThrows(InvalidBackupSnapshotException::class.java) { codec.decode(tampered) }
    }

    @Test
    fun decode_rejectsEnvelopeWhoseParentDoesNotMatchItsPayload() {
        val codec = BackupSnapshotCodec()
        val encoded = codec.encode(representativeBundle())
        val first = encoded.chunks.first()
        val payload =
            first.payload.replaceFirst(
                "\"parentId\":\"plan-a\"",
                "\"parentId\":\"different-plan\"",
            )
        assertNotEquals(first.payload, payload)
        val chunks =
            listOf(
                first.copy(
                    payload = payload,
                    encodedByteCount = payload.toByteArray(Charsets.UTF_8).size,
                    digest = digest(payload),
                )
            ) + encoded.chunks.drop(1)
        val entities =
            chunks.flatMap { chunk ->
                Json.parseToJsonElement(chunk.payload).jsonObject.getValue("entities").jsonArray
            }
        val tampered =
            encoded.copy(
                chunks = chunks,
                encodedByteCount = chunks.sumOf { it.encodedByteCount },
                contentDigest = digest(JsonArray(entities).toString()),
            )

        assertThrows(InvalidBackupSnapshotException::class.java) { codec.decode(tampered) }
    }

    @Test
    fun decodeForRestore_rejectsLineageFromADifferentSnapshot() {
        val codec = BackupSnapshotCodec()
        val encoded = codec.encode(representativeBundle())

        assertThrows(IllegalArgumentException::class.java) {
            codec.decodeForRestore(
                encoded,
                RestoreLineage(
                    ownerUid = "owner-a",
                    remoteBackupId = "backup-a",
                    remoteGeneration = 1,
                    remoteDigest = "different-digest",
                    sourceInstallationId = "installation-a",
                    completedAt = 1,
                ),
            )
        }
    }

    private fun representativeBundle(): BackupBundle {
        val plan = plan()
        val firstWorkout = workout()
        val secondWorkout =
            workout(
                id = "workout-b",
                dayOfWeek = 3,
                scheduledDate = "2026-07-15",
                title = "Strength B",
            )
        return BackupBundle(
            localChangeRevision = 9,
            weeklyPlans = listOf(plan),
            plannedWorkouts = listOf(firstWorkout, secondWorkout),
            plannedExercises =
                listOf(
                    plannedExercise(),
                    plannedExercise(
                        id = "planned-exercise-b",
                        workoutId = secondWorkout.id,
                        name = "Bench Press",
                    ),
                ),
            workoutLogs = listOf(log()),
            loggedExercises = listOf(loggedExercise()),
            loggedSets = listOf(loggedSet()),
            personalRecords = listOf(record(sourceWorkoutLogId = "log-a")),
        )
    }

    private fun plan() =
        WeeklyPlan(
            id = "plan-a",
            startDate = "2026-07-13",
            endDate = "2026-07-19",
            createdAt = 1_700_000_000_000,
        )

    private fun workout(
        id: String = "workout-a",
        dayOfWeek: Int = 1,
        scheduledDate: String = "2026-07-13",
        title: String = "Strength A",
    ) = PlannedWorkout(id, "plan-a", dayOfWeek, scheduledDate, title)

    private fun plannedExercise(
        id: String = "planned-exercise-a",
        workoutId: String = "workout-a",
        name: String = "Squat",
    ) = PlannedExercise(id, workoutId, name, 3, 5, 100.0, 0)

    private fun log() =
        WorkoutLog(
            id = "log-a",
            title = "Strength A",
            sourcePlannedWorkoutId = "workout-a",
            startedAt = 1_700_000_000_000,
            completedAt = 1_700_003_600_000,
            durationMinutes = 60,
            exerciseCount = 1,
        )

    private fun loggedExercise() =
        LoggedExercise("logged-exercise-a", "log-a", "Squat", 3, 5, 100.0, 0)

    private fun loggedSet() =
        LoggedSet(
            id = "logged-set-a",
            loggedExerciseId = "logged-exercise-a",
            setNumber = 1,
            reps = 5,
            weightKg = 100.0,
            completedAt = 1_700_003_600_000,
        )

    private fun record(
        id: String = "record-a",
        exerciseName: String = "Deadlift",
        normalizedExerciseName: String = "deadlift",
        sourceWorkoutLogId: String? = null,
    ) =
        PersonalRecord(
            id = id,
            exerciseName = exerciseName,
            normalizedExerciseName = normalizedExerciseName,
            weightKg = 180.5,
            achievedOn = "2026-07-16",
            sourceWorkoutLogId = sourceWorkoutLogId,
            createdAt = 1_700_000_000_000,
        )

    private fun digest(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString(
            ""
        ) { byte ->
            "%02x".format(byte)
        }
}
