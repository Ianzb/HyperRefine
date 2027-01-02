package cn.ianzb.hyperrefine.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64
import java.util.concurrent.TimeUnit

class HomeNativeConfigMirrorTest {

    @Test
    fun renderProducesNativeConfigForEnabledAndDisabled() {
        val enabled = HomeNativeConfigMirror.render(true)
        val disabled = HomeNativeConfigMirror.render(false)
        assertTrue(enabled.contains("updated_at="))
        assertTrue(enabled.contains("home_hide_recents_world_circulate=1\n"))
        assertTrue(disabled.contains("home_hide_recents_world_circulate=0\n"))
        assertFalse(enabled.contains("home_hide_recents_world_circulate=0"))
        assertFalse(disabled.contains("home_hide_recents_world_circulate=1"))
    }

    @Test
    fun renderHonorsExplicitUpdatedAt() {
        val content = HomeNativeConfigMirror.render(true, 123456789L)
        assertTrue(content.contains("updated_at=123456789\n"))
        org.junit.Assert.assertEquals(123456789L, HomeNativeConfigMirror.parseUpdatedAt(content))
    }

    @Test
    fun renderIncludesAllThreeNativeKeysAndRoundTripsParse() {
        val content = HomeNativeConfigMirror.render(
            enabled = true,
            updatedAt = 42L,
            drawerTitles = true,
            hideReport = true,
        )
        assertTrue(content.contains("home_hide_recents_world_circulate=1\n"))
        assertTrue(content.contains("home_show_drawer_titles_in_no_word=1\n"))
        assertTrue(content.contains("home_title_hide_report_text=1\n"))
        assertEquals(
            HomeNativeConfigMirror.MirrorVersion(42L, true, true, true),
            HomeNativeConfigMirror.parseExistingVersion(content),
        )

        val defaults = HomeNativeConfigMirror.render(false, 7L)
        assertTrue(defaults.contains("home_title_hide_report_text=0\n"))
        assertEquals(
            HomeNativeConfigMirror.MirrorVersion(7L, false, false, false),
            HomeNativeConfigMirror.parseExistingVersion(defaults),
        )
    }

    @Test
    fun legacyConfigWithoutReportKeyStillParsesWithReportOff() {
        val legacy = "updated_at=42\n" +
            "home_hide_recents_world_circulate=1\n" +
            "home_show_drawer_titles_in_no_word=0\n"
        assertEquals(
            HomeNativeConfigMirror.MirrorVersion(42L, true, false, false),
            HomeNativeConfigMirror.parseExistingVersion(legacy),
        )
        assertEquals(
            HomeNativeConfigMirror.MirrorVersion(42L, true, false, false),
            HomeNativeConfigMirror.parseExistingVersion(
                legacy + "home_title_hide_report_text=0\n",
            ),
        )
    }

    @Test
    fun reportToggleAdvancesVersionAndRefreshesAllCopiesContent() {
        val first = HomeNativeConfigMirror.planSync(
            desiredEnabled = true,
            nowMs = 1_000L,
            persisted = null,
            existingLocalContent = null,
            desiredDrawerTitles = true,
            desiredHideReport = false,
        )
        val persisted = HomeNativeConfigMirror.MirrorVersion(
            first.updatedAt,
            first.enabled,
            first.drawerTitles,
            first.hideReport,
        )
        val second = HomeNativeConfigMirror.planSync(
            desiredEnabled = true,
            nowMs = 1_000L,
            persisted = persisted,
            existingLocalContent = first.content,
            storedUpdatedAt = first.updatedAt,
            desiredDrawerTitles = true,
            desiredHideReport = true,
        )
        assertTrue(second.updatedAt > first.updatedAt)
        assertFalse(second.reusedVersion)
        assertTrue(second.persistVersion)
        assertTrue(second.localWriteNeeded)
        assertTrue(second.hideReport)
        assertTrue(second.content.contains("home_title_hide_report_text=1\n"))
        assertEquals(
            HomeNativeConfigMirror.MirrorVersion(second.updatedAt, true, true, true),
            HomeNativeConfigMirror.parseExistingVersion(second.content),
        )

        val steady = HomeNativeConfigMirror.planSync(
            desiredEnabled = true,
            nowMs = 1_000L,
            persisted = HomeNativeConfigMirror.MirrorVersion(
                second.updatedAt,
                second.enabled,
                second.drawerTitles,
                second.hideReport,
            ),
            existingLocalContent = second.content,
            storedUpdatedAt = second.updatedAt,
            desiredDrawerTitles = true,
            desiredHideReport = true,
        )
        assertTrue(steady.reusedVersion)
        assertFalse(steady.persistVersion)
        assertFalse(steady.localWriteNeeded)
        assertEquals(second.content, steady.content)
    }

    @Test
    fun reportConflictAtSameVersionForcesNewerTimestamp() {
        val version = 5_000_000L
        val persisted = HomeNativeConfigMirror.MirrorVersion(version, true, false, false)
        val existing = HomeNativeConfigMirror.render(
            enabled = true,
            updatedAt = version,
            drawerTitles = false,
            hideReport = true,
        )
        val plan = HomeNativeConfigMirror.planSync(
            desiredEnabled = true,
            nowMs = 1_000L,
            persisted = persisted,
            existingLocalContent = existing,
            storedUpdatedAt = version,
            desiredDrawerTitles = false,
            desiredHideReport = true,
        )
        assertEquals(version + 1L, plan.updatedAt)
        assertFalse(plan.reusedVersion)
        assertTrue(plan.persistVersion)
        assertTrue(plan.localWriteNeeded)
        assertTrue(plan.hideReport)
    }

    @Test
    fun mirrorVersionStateCarriesReportFlagAcrossPlans() {
        val state = HomeNativeConfigMirror.MirrorVersionState(null, 0L)
        assertFalse(state.plan(desiredEnabled = true, nowMs = 5_000_000L, existingLocalContent = null).hideReport)
        val changed = state.plan(
            desiredEnabled = true,
            nowMs = 1_000L,
            existingLocalContent = null,
            desiredHideReport = true,
        )
        assertTrue(changed.hideReport)
        assertTrue(changed.updatedAt > 5_000_000L)
        assertEquals(true, changed.hideReport)
    }

    @Test
    fun restartedProcessAfterClockRollbackStillProducesNewerTimestamp() {
        val firstNow = 1_800_000_000_000L
        val firstSeed = HomeNativeConfigMirror.seedUpdatedAt(0L, null)
        val firstAt = HomeNativeConfigMirror.nextUpdatedAt(firstSeed, firstNow)
        val firstContent = HomeNativeConfigMirror.render(true, firstAt)

        // 模拟进程重启：内存状态丢失，只能从持久化偏好与已有外部配置恢复版本基准；
        // 重启后系统时钟被回拨到更早时间。
        val restartedSeed = HomeNativeConfigMirror.seedUpdatedAt(firstAt, firstContent)
        val secondAt = HomeNativeConfigMirror.nextUpdatedAt(restartedSeed, firstNow - 86_400_000L)
        val secondContent = HomeNativeConfigMirror.render(false, secondAt)

        assertTrue(secondAt > firstAt)
        assertTrue(HomeNativeConfigMirror.parseUpdatedAt(secondContent) > HomeNativeConfigMirror.parseUpdatedAt(firstContent))
    }

    @Test
    fun restartSeedsVersionFromExistingConfigWhenPersistedPrefsAreMissing() {
        val existing = HomeNativeConfigMirror.render(true, 9_000_000L)
        val seed = HomeNativeConfigMirror.seedUpdatedAt(0L, existing)
        val next = HomeNativeConfigMirror.nextUpdatedAt(seed, 1_000L)
        assertTrue(next > 9_000_000L)
    }

    @Test
    fun parseUpdatedAtRejectsMalformedOrDuplicateTimestamp() {
        org.junit.Assert.assertEquals(0L, HomeNativeConfigMirror.parseUpdatedAt(null))
        org.junit.Assert.assertEquals(0L, HomeNativeConfigMirror.parseUpdatedAt("version=1\n"))
        org.junit.Assert.assertEquals(0L, HomeNativeConfigMirror.parseUpdatedAt("updated_at=abc\n"))
        org.junit.Assert.assertEquals(0L, HomeNativeConfigMirror.parseUpdatedAt("updated_at=-1\n"))
        org.junit.Assert.assertEquals(
            0L,
            HomeNativeConfigMirror.parseUpdatedAt("updated_at=5\nupdated_at=6\n"),
        )
    }

    @Test
    fun unchangedColdStartReusesPersistedVersionWithoutWriteOrCommit() {
        val existing = HomeNativeConfigMirror.render(true, 5_000_000L)
        val persisted = HomeNativeConfigMirror.MirrorVersion(5_000_000L, true)
        val plan = HomeNativeConfigMirror.planSync(
            desiredEnabled = true,
            nowMs = 1_000L,
            persisted = persisted,
            existingLocalContent = existing,
            storedUpdatedAt = 5_000_000L,
        )

        assertEquals(5_000_000L, plan.updatedAt)
        assertEquals(existing, plan.content)
        assertTrue(plan.reusedVersion)
        assertFalse(plan.persistVersion)
        assertFalse(plan.localWriteNeeded)
    }

    @Test
    fun unchangedColdStartReusesExistingConfigWhenPersistedPrefsAreMissing() {
        val existing = HomeNativeConfigMirror.render(true, 9_000_000L)
        val plan = HomeNativeConfigMirror.planSync(
            desiredEnabled = true,
            nowMs = 1_000L,
            persisted = null,
            existingLocalContent = existing,
            storedUpdatedAt = 0L,
        )

        assertEquals(9_000_000L, plan.updatedAt)
        assertTrue(plan.reusedVersion)
        assertTrue(plan.persistVersion)
        assertFalse(plan.localWriteNeeded)
    }

    @Test
    fun storedTimestampFloorPreventsReusingOlderExistingConfig() {
        val existing = HomeNativeConfigMirror.render(true, 5_000_000L)
        val plan = HomeNativeConfigMirror.planSync(
            desiredEnabled = true,
            nowMs = 1_000L,
            persisted = null,
            existingLocalContent = existing,
            storedUpdatedAt = 10_000_000L,
        )

        assertEquals(10_000_001L, plan.updatedAt)
        assertFalse(plan.reusedVersion)
        assertTrue(plan.persistVersion)
        assertTrue(plan.localWriteNeeded)
    }

    @Test
    fun missingOrCorruptLocalCopyIsRepairedWithReusedVersion() {
        val persisted = HomeNativeConfigMirror.MirrorVersion(5_000_000L, true)
        val expected = HomeNativeConfigMirror.render(true, 5_000_000L)
        for (existing in listOf(null, "corrupt", HomeNativeConfigMirror.render(false, 4_000_000L))) {
            val plan = HomeNativeConfigMirror.planSync(
                desiredEnabled = true,
                nowMs = 1_000L,
                persisted = persisted,
                existingLocalContent = existing,
                storedUpdatedAt = 5_000_000L,
            )

            assertEquals(5_000_000L, plan.updatedAt)
            assertEquals(expected, plan.content)
            assertTrue(plan.reusedVersion)
            assertFalse(plan.persistVersion)
            assertTrue(plan.localWriteNeeded)
        }
    }

    @Test
    fun conflictingLocalCopyAtSameVersionForcesNewerTimestamp() {
        val persisted = HomeNativeConfigMirror.MirrorVersion(5_000_000L, true)
        val conflicting = HomeNativeConfigMirror.render(false, 5_000_000L)
        val plan = HomeNativeConfigMirror.planSync(
            desiredEnabled = true,
            nowMs = 1_000L,
            persisted = persisted,
            existingLocalContent = conflicting,
            storedUpdatedAt = 5_000_000L,
        )

        assertEquals(5_000_001L, plan.updatedAt)
        assertFalse(plan.reusedVersion)
        assertTrue(plan.persistVersion)
        assertTrue(plan.localWriteNeeded)
    }

    @Test
    fun localMatchingConfigRejectsOppositePersistedStateAtSameVersion() {
        val version = 5_000_000L
        for (desired in listOf(true, false)) {
            val persisted = HomeNativeConfigMirror.MirrorVersion(version, !desired)
            val existing = HomeNativeConfigMirror.render(desired, version)
            val plan = HomeNativeConfigMirror.planSync(
                desiredEnabled = desired,
                nowMs = 1_000L,
                persisted = persisted,
                existingLocalContent = existing,
                storedUpdatedAt = version,
            )

            assertEquals(version + 1, plan.updatedAt)
            assertFalse(plan.reusedVersion)
            assertTrue(plan.persistVersion)
            assertTrue(plan.localWriteNeeded)
            assertEquals(desired, plan.enabled)
        }
    }

    @Test
    fun consecutiveToggleOperationsKeepMonotonicVersionsAndLatestContent() {
        var persisted: HomeNativeConfigMirror.MirrorVersion? = null
        var existing: String? = null
        var storedUpdatedAt = 0L
        val now = 1_000_000L
        var previousAt = 0L

        for (enabled in listOf(true, false, true, false, true)) {
            val plan = HomeNativeConfigMirror.planSync(
                desiredEnabled = enabled,
                nowMs = now,
                persisted = persisted,
                existingLocalContent = existing,
                storedUpdatedAt = storedUpdatedAt,
            )
            assertTrue(plan.updatedAt > previousAt)
            assertEquals(enabled, plan.enabled)
            assertEquals(HomeNativeConfigMirror.render(enabled, plan.updatedAt), plan.content)
            assertTrue(plan.localWriteNeeded)
            assertTrue(plan.persistVersion)
            persisted = HomeNativeConfigMirror.MirrorVersion(plan.updatedAt, plan.enabled)
            storedUpdatedAt = plan.updatedAt
            existing = plan.content
            previousAt = plan.updatedAt
        }

        val steady = HomeNativeConfigMirror.planSync(
            desiredEnabled = true,
            nowMs = now + 500L,
            persisted = persisted,
            existingLocalContent = existing,
            storedUpdatedAt = storedUpdatedAt,
        )
        assertTrue(steady.reusedVersion)
        assertFalse(steady.persistVersion)
        assertFalse(steady.localWriteNeeded)
        assertEquals(previousAt, steady.updatedAt)
    }

    @Test
    fun persistedVersionForDifferentEnabledStateIsNotReused() {
        val persisted = HomeNativeConfigMirror.MirrorVersion(5_000_000L, true)
        val existing = HomeNativeConfigMirror.render(true, 5_000_000L)
        val plan = HomeNativeConfigMirror.planSync(
            desiredEnabled = false,
            nowMs = 1_000L,
            persisted = persisted,
            existingLocalContent = existing,
            storedUpdatedAt = 5_000_000L,
        )

        assertEquals(5_000_001L, plan.updatedAt)
        assertFalse(plan.reusedVersion)
        assertTrue(plan.persistVersion)
        assertTrue(plan.localWriteNeeded)
        assertEquals(false, plan.enabled)
    }

    @Test
    fun restartAfterClockRollbackReusesUnchangedVersionButAdvancesChangedState() {
        val firstNow = 1_800_000_000_000L
        val first = HomeNativeConfigMirror.planSync(
            desiredEnabled = true,
            nowMs = firstNow,
            persisted = null,
            existingLocalContent = null,
            storedUpdatedAt = 0L,
        )
        val persisted = HomeNativeConfigMirror.MirrorVersion(first.updatedAt, first.enabled)
        val rollbackNow = firstNow - 86_400_000L

        val unchanged = HomeNativeConfigMirror.planSync(
            desiredEnabled = true,
            nowMs = rollbackNow,
            persisted = persisted,
            existingLocalContent = first.content,
            storedUpdatedAt = persisted.updatedAt,
        )
        assertEquals(first.updatedAt, unchanged.updatedAt)
        assertTrue(unchanged.reusedVersion)
        assertFalse(unchanged.persistVersion)
        assertFalse(unchanged.localWriteNeeded)

        val changed = HomeNativeConfigMirror.planSync(
            desiredEnabled = false,
            nowMs = rollbackNow,
            persisted = persisted,
            existingLocalContent = first.content,
            storedUpdatedAt = persisted.updatedAt,
        )
        assertTrue(changed.updatedAt > first.updatedAt)
        assertFalse(changed.reusedVersion)
        assertTrue(changed.persistVersion)
        assertTrue(changed.localWriteNeeded)
    }

    @Test
    fun parseExistingVersionRequiresValidTimestampAndKey() {
        assertEquals(
            HomeNativeConfigMirror.MirrorVersion(42L, true),
            HomeNativeConfigMirror.parseExistingVersion(HomeNativeConfigMirror.render(true, 42L)),
        )
        assertNull(HomeNativeConfigMirror.parseExistingVersion("updated_at=42\n"))
        assertNull(HomeNativeConfigMirror.parseExistingVersion("home_hide_recents_world_circulate=1\n"))
        assertNull(HomeNativeConfigMirror.parseExistingVersion("updated_at=0\nhome_hide_recents_world_circulate=1\n"))
        assertNull(
            HomeNativeConfigMirror.parseExistingVersion(
                "updated_at=42\nhome_hide_recents_world_circulate=2\n",
            ),
        )
    }

    @Test
    fun syncDrainExceptionReleasesRunningWhenNoNewRequestQueued() {
        val coordinator = MirrorSyncCoordinator()
        assertTrue(coordinator.request())
        val errors = mutableListOf<Throwable>()
        val synced = mutableListOf<Boolean>()

        coordinator.drain<Boolean>(
            readValue = { throw IllegalStateException("read failed") },
            sync = { synced += it },
            onError = { errors += it },
        )

        assertEquals(1, errors.size)
        assertTrue(errors.single() is IllegalStateException)
        assertTrue(synced.isEmpty())

        assertTrue(coordinator.request())
        coordinator.drain(
            readValue = { true },
            sync = { synced += it },
            onError = { errors += it },
        )
        assertEquals(listOf(true), synced)
        assertEquals(1, errors.size)
    }

    @Test
    fun syncDrainExceptionDoesNotLoseRequestQueuedWhileFailing() {
        val coordinator = MirrorSyncCoordinator()
        assertTrue(coordinator.request())
        var reads = 0
        val errors = mutableListOf<Throwable>()
        val synced = mutableListOf<Boolean>()

        coordinator.drain(
            readValue = {
                reads++
                if (reads == 1) {
                    assertFalse(coordinator.request())
                    throw IllegalStateException("read failed")
                }
                true
            },
            sync = { synced += it },
            onError = { errors += it },
        )

        assertEquals(2, reads)
        assertEquals(1, errors.size)
        assertEquals(listOf(true), synced)
        assertTrue(coordinator.request())
    }

    @Test
    fun syncRequestsWhileDrainingCoalesceIntoFollowUpPass() {
        val coordinator = MirrorSyncCoordinator()
        assertTrue(coordinator.request())
        var reads = 0
        val synced = mutableListOf<Boolean>()

        coordinator.drain(
            readValue = {
                reads++
                if (reads == 1) {
                    assertFalse(coordinator.request())
                    false
                } else {
                    true
                }
            },
            sync = { synced += it },
            onError = { throw AssertionError("unexpected", it) },
        )

        assertEquals(2, reads)
        assertEquals(listOf(false, true), synced)
        assertTrue(coordinator.request())
    }

    @Test
    fun deviceProtectedIntegrityCheckIsLowFrequencyAndContentAware() {
        val content = HomeNativeConfigMirror.render(true, 1L)
        val interval = DeviceProtectedSyncPolicy.INTEGRITY_CHECK_INTERVAL_MS

        assertTrue(DeviceProtectedSyncPolicy.shouldVerify(null, content, 0L, 1L))
        assertTrue(DeviceProtectedSyncPolicy.shouldVerify("old", content, 1_000L, 1_001L))
        assertTrue(DeviceProtectedSyncPolicy.shouldVerify(content, content, 0L, 1_000L))
        assertFalse(
            DeviceProtectedSyncPolicy.shouldVerify(
                content,
                content,
                1_000L,
                1_000L + interval - 1L,
            ),
        )
        assertTrue(
            DeviceProtectedSyncPolicy.shouldVerify(
                content,
                content,
                1_000L,
                1_000L + interval,
            ),
        )
        assertFalse(DeviceProtectedSyncPolicy.shouldVerify(content, content, 5_000L, 1_000L))
    }

    @Test
    fun deviceProtectedCommandAtomicallyWritesLauncherDeviceProtectedPath() {
        val content = HomeNativeConfigMirror.render(true)
        val command = HomeNativeConfigMirror.deviceProtectedCommand(content)
        val encoded = Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8))

        assertEquals(
            "/data/user_de/0/com.miui.home/files/hyperrefine-native.conf",
            HomeNativeConfigMirror.DEVICE_PROTECTED_CONFIG_PATH,
        )
        assertTrue(command.contains("cd /data/user_de/0/com.miui.home"))
        assertTrue(command.contains("printf '%s' '$encoded' | base64 -d"))
        assertTrue(command.contains("umask 077"))
        assertTrue(command.contains("owner=\$(stat -c '%u:%g' .)"))
        assertTrue(command.contains("chown \"\$owner\" \"\$tmp\""))
        assertTrue(command.contains("chmod 600 \"\$tmp\""))
        assertTrue(command.contains("mv -fT \"\$tmp\" files/hyperrefine-native.conf"))
        assertTrue(command.contains("restorecon \"files/hyperrefine-native.conf\""))
        assertTrue(command.contains("base64 < \"files/hyperrefine-native.conf\" | tr -d '\\n'"))
        assertTrue(command.contains("exit 0"))
    }

    @Test
    fun rootProcessTimeoutDestroysBeforeReadingBlockedOutput() {
        val events = mutableListOf<String>()
        val process = FakeRootProcess(
            exits = false,
            outputReadDelayMs = 500L,
            events = events,
        )
        val startedAt = System.nanoTime()
        val result = RootProcessRunner.run(process, timeoutMs = 25L)
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        assertTrue(result is RootProcessResult.TimedOut)
        assertTrue("timeout handling blocked for ${elapsedMs}ms", elapsedMs < 400L)
        assertTrue(events.contains("destroyForcibly"))
        assertFalse(events.contains("read"))
        val destroyIndex = events.indexOf("destroyForcibly")
        val streamOpenIndex = events.indexOf("getInputStream")
        if (streamOpenIndex >= 0) assertTrue(destroyIndex < streamOpenIndex)
    }

    @Test
    fun rootProcessSuccessReturnsTrimmedOutputAndExitCode() {
        val events = mutableListOf<String>()
        val process = FakeRootProcess(
            exits = true,
            exitCode = 7,
            output = " root denied \n",
            events = events,
        )
        val result = RootProcessRunner.run(process, timeoutMs = 1_000L)

        val finished = result as RootProcessResult.Finished
        assertEquals(7, finished.exitCode)
        assertEquals("root denied", finished.output)
        assertTrue(events.contains("read"))
        assertFalse(events.contains("destroyForcibly"))
    }

    @Test
    fun syncChannelExceptionDoesNotBlockLaterChannels() {
        val ran = mutableListOf<String>()
        val failed = mutableListOf<String>()
        runIsolatedSyncChannels(
            channels = listOf(
                "local" to {
                    ran += "local"
                    throw IllegalStateException("external media unavailable")
                },
                "remote" to { ran += "remote" },
                "device-protected" to {
                    ran += "device-protected"
                    throw SecurityException("root wrapper broken")
                },
                "after" to { ran += "after" },
            ),
            onError = { name, _ -> failed += name },
        )

        assertEquals(listOf("local", "remote", "device-protected", "after"), ran)
        assertEquals(listOf("local", "device-protected"), failed)
    }

    @Test
    fun externalMediaDirectoryLookupFailureIsIsolated() {
        assertNull(
            LocalMirrorSyncPolicy.resolveDirectory {
                throw IllegalStateException("storage service died")
            },
        )
        assertNull(LocalMirrorSyncPolicy.resolveDirectory { null })
        val first = java.io.File("first")
        assertEquals(
            first,
            LocalMirrorSyncPolicy.resolveDirectory {
                arrayOf(first, java.io.File("second"))
            },
        )
    }

    @Test
    fun localSyncPolicySkipsDiskReadsUntilIntegrityInterval() {
        val content = HomeNativeConfigMirror.render(true, 1L)
        val interval = LocalMirrorSyncPolicy.INTEGRITY_CHECK_INTERVAL_MS
        var reads = 0

        val skipped = LocalMirrorSyncPolicy.decide(
            lastContent = content,
            content = content,
            lastVerifiedAtMs = 1_000L,
            nowMs = 1_000L + interval - 1L,
            fileExists = true,
            readContent = {
                reads++
                content
            },
        )
        assertEquals(LocalMirrorSyncPolicy.Action.Skip, skipped)
        assertEquals(0, reads)

        val verified = LocalMirrorSyncPolicy.decide(
            lastContent = content,
            content = content,
            lastVerifiedAtMs = 1_000L,
            nowMs = 1_000L + interval,
            fileExists = true,
            readContent = {
                reads++
                content
            },
        )
        assertEquals(LocalMirrorSyncPolicy.Action.MarkVerified, verified)
        assertEquals(1, reads)
    }

    @Test
    fun localSyncPolicyRewritesMissingEmptyCorruptOrChangedFile() {
        val content = HomeNativeConfigMirror.render(true, 1L)
        val interval = LocalMirrorSyncPolicy.INTEGRITY_CHECK_INTERVAL_MS
        val due = 1_000L + interval

        val missing = LocalMirrorSyncPolicy.decide(
            lastContent = content,
            content = content,
            lastVerifiedAtMs = due,
            nowMs = due,
            fileExists = false,
            readContent = { throw AssertionError("missing file should not be read") },
        )
        assertEquals(LocalMirrorSyncPolicy.Action.Write, missing)

        for (damaged in listOf("", "corrupt", HomeNativeConfigMirror.render(false, 1L))) {
            val repaired = LocalMirrorSyncPolicy.decide(
                lastContent = content,
                content = content,
                lastVerifiedAtMs = 1_000L,
                nowMs = due,
                fileExists = true,
                readContent = { damaged },
            )
            assertEquals(LocalMirrorSyncPolicy.Action.Write, repaired)
        }

        val readFailure = LocalMirrorSyncPolicy.decide(
            lastContent = content,
            content = content,
            lastVerifiedAtMs = 1_000L,
            nowMs = due,
            fileExists = true,
            readContent = { throw IllegalStateException("read failed") },
        )
        assertEquals(LocalMirrorSyncPolicy.Action.Write, readFailure)

        val unchangedContentChange = LocalMirrorSyncPolicy.decide(
            lastContent = content,
            content = HomeNativeConfigMirror.render(false, 2L),
            lastVerifiedAtMs = 1_000L,
            nowMs = 1_001L,
            fileExists = true,
            readContent = { throw AssertionError("changed content must write immediately") },
        )
        assertEquals(LocalMirrorSyncPolicy.Action.Write, unchangedContentChange)
    }

    @Test
    fun persistFailureRetriesSameConfigWithoutVersionChurn() {
        val state = HomeNativeConfigMirror.MirrorVersionState(
            persistedVersion = HomeNativeConfigMirror.MirrorVersion(5_000_000L, true),
            persistedUpdatedAt = 5_000_000L,
        )
        val first = state.plan(
            desiredEnabled = false,
            nowMs = 1_000L,
            existingLocalContent = HomeNativeConfigMirror.render(true, 5_000_000L),
        )
        assertEquals(5_000_001L, first.updatedAt)
        assertTrue(first.persistVersion)
        state.markPersisted(first, committed = false)

        val retry = state.plan(
            desiredEnabled = false,
            nowMs = 2_000L,
            existingLocalContent = first.content,
        )
        assertEquals(first.updatedAt, retry.updatedAt)
        assertTrue(retry.reusedVersion)
        assertTrue(retry.persistVersion)
        assertFalse(retry.localWriteNeeded)
        state.markPersisted(retry, committed = true)

        val steady = state.plan(
            desiredEnabled = false,
            nowMs = 3_000L,
            existingLocalContent = first.content,
        )
        assertEquals(first.updatedAt, steady.updatedAt)
        assertFalse(steady.persistVersion)
        assertFalse(steady.localWriteNeeded)
    }

    @Test
    fun persistAndLocalFailureStillAdvanceVersionOnRetryAfterClockRollback() {
        val state = HomeNativeConfigMirror.MirrorVersionState(
            persistedVersion = HomeNativeConfigMirror.MirrorVersion(5_000_000L, false),
            persistedUpdatedAt = 5_000_000L,
        )
        val oldLocal = HomeNativeConfigMirror.render(false, 5_000_000L)
        val first = state.plan(
            desiredEnabled = true,
            nowMs = 1_000L,
            existingLocalContent = oldLocal,
        )
        assertEquals(5_000_001L, first.updatedAt)
        state.markPersisted(first, committed = false)

        val retry = state.plan(
            desiredEnabled = true,
            nowMs = 1_000L,
            existingLocalContent = oldLocal,
        )
        assertEquals(first.updatedAt + 1L, retry.updatedAt)
        assertTrue(retry.persistVersion)
        assertFalse(retry.reusedVersion)
        assertTrue(retry.localWriteNeeded)
        assertEquals(HomeNativeConfigMirror.render(true, retry.updatedAt), retry.content)
    }

    @Test
    fun restartAfterPersistFailureReusesLocalMirrorAndRetriesPersist() {
        val persisted = HomeNativeConfigMirror.MirrorVersion(5_000_000L, true)
        val first = HomeNativeConfigMirror.MirrorVersionState(persisted, persisted.updatedAt)
            .plan(
                desiredEnabled = false,
                nowMs = 1_000L,
                existingLocalContent = HomeNativeConfigMirror.render(true, 5_000_000L),
            )
        assertEquals(5_000_001L, first.updatedAt)

        val restarted = HomeNativeConfigMirror.MirrorVersionState(persisted, persisted.updatedAt)
        val coldStart = restarted.plan(
            desiredEnabled = false,
            nowMs = 1_000L,
            existingLocalContent = first.content,
        )
        assertEquals(first.updatedAt, coldStart.updatedAt)
        assertTrue(coldStart.reusedVersion)
        assertTrue(coldStart.persistVersion)
        assertFalse(coldStart.localWriteNeeded)
    }

    @Test
    fun renderWritesBothHomeFeatureKeys() {
        val disabled = HomeNativeConfigMirror.render(false, 42L, false)
        val worldOnly = HomeNativeConfigMirror.render(true, 42L, false)
        val drawerOnly = HomeNativeConfigMirror.render(false, 42L, true)
        val both = HomeNativeConfigMirror.render(true, 42L, true)

        assertTrue(disabled.contains("home_hide_recents_world_circulate=0\n"))
        assertTrue(disabled.contains("home_show_drawer_titles_in_no_word=0\n"))
        assertTrue(worldOnly.contains("home_hide_recents_world_circulate=1\n"))
        assertTrue(worldOnly.contains("home_show_drawer_titles_in_no_word=0\n"))
        assertTrue(drawerOnly.contains("home_hide_recents_world_circulate=0\n"))
        assertTrue(drawerOnly.contains("home_show_drawer_titles_in_no_word=1\n"))
        assertTrue(both.contains("home_hide_recents_world_circulate=1\n"))
        assertTrue(both.contains("home_show_drawer_titles_in_no_word=1\n"))
    }

    @Test
    fun parseExistingVersionAcceptsSingleFeatureKeyAndRejectsDrawerErrors() {
        assertEquals(
            HomeNativeConfigMirror.MirrorVersion(42L, true, false),
            HomeNativeConfigMirror.parseExistingVersion(
                "updated_at=42\nhome_hide_recents_world_circulate=1\n",
            ),
        )
        assertEquals(
            HomeNativeConfigMirror.MirrorVersion(42L, false, true),
            HomeNativeConfigMirror.parseExistingVersion(
                "updated_at=42\nhome_show_drawer_titles_in_no_word=1\n",
            ),
        )
        assertEquals(
            HomeNativeConfigMirror.MirrorVersion(42L, true, true),
            HomeNativeConfigMirror.parseExistingVersion(HomeNativeConfigMirror.render(true, 42L, true)),
        )
        assertNull(
            HomeNativeConfigMirror.parseExistingVersion(
                "updated_at=42\nhome_hide_recents_world_circulate=1\nhome_hide_recents_world_circulate=1\n",
            ),
        )
        assertNull(
            HomeNativeConfigMirror.parseExistingVersion(
                "updated_at=42\nhome_show_drawer_titles_in_no_word=1\n" +
                    "home_show_drawer_titles_in_no_word=1\n",
            ),
        )
        assertNull(
            HomeNativeConfigMirror.parseExistingVersion(
                "updated_at=42\nhome_show_drawer_titles_in_no_word=2\n",
            ),
        )
    }

    @Test
    fun drawerTitleToggleAdvancesVersionWhileSteadyStateIsReused() {
        val existing = HomeNativeConfigMirror.render(true, 5_000_000L, false)
        val persisted = HomeNativeConfigMirror.MirrorVersion(5_000_000L, true, false)
        val changed = HomeNativeConfigMirror.planSync(
            desiredEnabled = true,
            nowMs = 1_000L,
            persisted = persisted,
            existingLocalContent = existing,
            storedUpdatedAt = 5_000_000L,
            desiredDrawerTitles = true,
        )

        assertEquals(5_000_001L, changed.updatedAt)
        assertTrue(changed.drawerTitles)
        assertFalse(changed.reusedVersion)
        assertTrue(changed.persistVersion)
        assertTrue(changed.localWriteNeeded)
        assertEquals(
            HomeNativeConfigMirror.render(true, 5_000_001L, true),
            changed.content,
        )

        val steady = HomeNativeConfigMirror.planSync(
            desiredEnabled = true,
            nowMs = 2_000L,
            persisted = HomeNativeConfigMirror.MirrorVersion(5_000_001L, true, true),
            existingLocalContent = changed.content,
            storedUpdatedAt = 5_000_001L,
            desiredDrawerTitles = true,
        )
        assertEquals(5_000_001L, steady.updatedAt)
        assertTrue(steady.reusedVersion)
        assertFalse(steady.persistVersion)
        assertFalse(steady.localWriteNeeded)
    }

    @Test
    fun drawerStateConflictAtSameVersionForcesNewerTimestamp() {
        val version = 5_000_000L
        val persisted = HomeNativeConfigMirror.MirrorVersion(version, true, true)
        val conflicting = HomeNativeConfigMirror.render(true, version, false)
        val plan = HomeNativeConfigMirror.planSync(
            desiredEnabled = true,
            nowMs = 1_000L,
            persisted = persisted,
            existingLocalContent = conflicting,
            storedUpdatedAt = version,
            desiredDrawerTitles = true,
        )

        assertEquals(version + 1L, plan.updatedAt)
        assertTrue(plan.drawerTitles)
        assertFalse(plan.reusedVersion)
        assertTrue(plan.persistVersion)
        assertTrue(plan.localWriteNeeded)
    }

    @Test
    fun versionStateRetriesDrawerPersistWithoutVersionChurn() {
        val state = HomeNativeConfigMirror.MirrorVersionState(
            persistedVersion = HomeNativeConfigMirror.MirrorVersion(5_000_000L, false, false),
            persistedUpdatedAt = 5_000_000L,
        )
        val first = state.plan(
            desiredEnabled = true,
            nowMs = 1_000L,
            existingLocalContent = HomeNativeConfigMirror.render(false, 5_000_000L, false),
            desiredDrawerTitles = true,
        )
        assertEquals(5_000_001L, first.updatedAt)
        assertTrue(first.persistVersion)
        state.markPersisted(first, committed = false)

        val retry = state.plan(
            desiredEnabled = true,
            nowMs = 2_000L,
            existingLocalContent = first.content,
            desiredDrawerTitles = true,
        )
        assertEquals(first.updatedAt, retry.updatedAt)
        assertTrue(retry.reusedVersion)
        assertTrue(retry.persistVersion)
        assertFalse(retry.localWriteNeeded)
        state.markPersisted(retry, committed = true)

        val toggled = state.plan(
            desiredEnabled = true,
            nowMs = 3_000L,
            existingLocalContent = retry.content,
            desiredDrawerTitles = false,
        )
        assertEquals(first.updatedAt + 1L, toggled.updatedAt)
        assertFalse(toggled.reusedVersion)
        assertFalse(toggled.drawerTitles)
        assertTrue(toggled.persistVersion)
        assertTrue(toggled.localWriteNeeded)
    }

    @Test
    fun syncCoordinatorDrainHandlesCombinedHomeTarget() {
        val coordinator = MirrorSyncCoordinator()
        assertTrue(coordinator.request())
        val synced = mutableListOf<HomeNativeConfigMirror.MirrorTarget>()
        coordinator.drain(
            readValue = { HomeNativeConfigMirror.MirrorTarget(enabled = true, drawerTitles = true) },
            sync = { synced += it },
            onError = { throw AssertionError("unexpected", it) },
        )
        assertEquals(
            listOf(HomeNativeConfigMirror.MirrorTarget(enabled = true, drawerTitles = true)),
            synced,
        )
    }

    @Test
    fun renderIncludesAllFourteenNativeKeysAndRoundTripsParse() {
        val content = HomeNativeConfigMirror.render(
            enabled = true,
            updatedAt = 42L,
            drawerTitles = true,
            hideReport = true,
            shareApp = true,
            shortcutGlass = true,
            dockFixedApps = true,
            dockRecentApps = true,
            hideAppDetails = true,
            hideUninstall = true,
            hideSmallWindow = true,
            hideSplitScreen = true,
            hideIconSize = true,
            hideEdit = true,
            hideDelete = true,
        )
        listOf(
            "home_hide_recents_world_circulate",
            "home_show_drawer_titles_in_no_word",
            "home_title_hide_report_text",
            "home_long_press_share_app",
            "home_shortcut_menu_soft_glass",
            "home_tablet_dock_unlock_apps",
            "home_tablet_dock_unlock_recents",
            "home_shortcut_hide_app_details",
            "home_shortcut_hide_uninstall",
            "home_shortcut_hide_small_window",
            "home_shortcut_hide_split_screen",
            "home_shortcut_hide_icon_size",
            "home_shortcut_hide_edit",
            "home_shortcut_hide_delete",
        ).forEach { key ->
            assertTrue("$key=1", content.contains("$key=1\n"))
        }
        assertEquals(
            HomeNativeConfigMirror.MirrorVersion(
                42L,
                true,
                true,
                true,
                true,
                true,
                true,
                true,
                true,
                true,
                true,
                true,
                true,
                true,
                true,
            ),
            HomeNativeConfigMirror.parseExistingVersion(content),
        )

        val defaults = HomeNativeConfigMirror.render(false, 7L)
        listOf(
            "home_long_press_share_app",
            "home_shortcut_menu_soft_glass",
            "home_tablet_dock_unlock_apps",
            "home_tablet_dock_unlock_recents",
            "home_shortcut_hide_app_details",
            "home_shortcut_hide_uninstall",
            "home_shortcut_hide_small_window",
            "home_shortcut_hide_split_screen",
            "home_shortcut_hide_icon_size",
            "home_shortcut_hide_edit",
            "home_shortcut_hide_delete",
        ).forEach { key ->
            assertTrue("$key=0", defaults.contains("$key=0\n"))
        }
        assertEquals(
            HomeNativeConfigMirror.MirrorVersion(7L, false),
            HomeNativeConfigMirror.parseExistingVersion(defaults),
        )
    }

    @Test
    fun legacyConfigWithoutNewKeysParsesNewFeaturesOff() {
        val legacy = "updated_at=42\n" +
            "home_hide_recents_world_circulate=1\n" +
            "home_show_drawer_titles_in_no_word=0\n"
        val parsed = HomeNativeConfigMirror.parseExistingVersion(legacy)
        assertEquals(HomeNativeConfigMirror.MirrorVersion(42L, true, false, false), parsed)
        assertFalse(parsed!!.shareApp)
        assertFalse(parsed.shortcutGlass)
        assertFalse(parsed.dockFixedApps)
        assertFalse(parsed.dockRecentApps)
        assertFalse(parsed.hideAppDetails)
        assertFalse(parsed.hideUninstall)
        assertFalse(parsed.hideSmallWindow)
        assertFalse(parsed.hideSplitScreen)
        assertFalse(parsed.hideIconSize)
        assertFalse(parsed.hideEdit)
        assertFalse(parsed.hideDelete)
    }

    @Test
    fun parseExistingVersionRejectsMalformedNewFeatureEntries() {
        val newKeys = listOf(
            "home_long_press_share_app",
            "home_shortcut_menu_soft_glass",
            "home_tablet_dock_unlock_apps",
            "home_tablet_dock_unlock_recents",
            "home_shortcut_hide_app_details",
            "home_shortcut_hide_uninstall",
            "home_shortcut_hide_small_window",
            "home_shortcut_hide_split_screen",
            "home_shortcut_hide_icon_size",
            "home_shortcut_hide_edit",
            "home_shortcut_hide_delete",
        )
        for ((index, key) in newKeys.withIndex()) {
            assertNull(
                HomeNativeConfigMirror.parseExistingVersion(
                    "updated_at=42\n$key=1\n$key=1\n",
                ),
            )
            assertNull(
                HomeNativeConfigMirror.parseExistingVersion("updated_at=42\n$key=2\n"),
            )
            val parsed = HomeNativeConfigMirror.parseExistingVersion("updated_at=42\n$key=1\n")
            val values = listOf(
                parsed!!.shareApp,
                parsed.shortcutGlass,
                parsed.dockFixedApps,
                parsed.dockRecentApps,
                parsed.hideAppDetails,
                parsed.hideUninstall,
                parsed.hideSmallWindow,
                parsed.hideSplitScreen,
                parsed.hideIconSize,
                parsed.hideEdit,
                parsed.hideDelete,
            )
            assertTrue(values[index])
            assertEquals(1, values.count { it })
        }
    }

    @Test
    fun newFeatureToggleAdvancesVersionAndSteadyStateIsReused() {
        val base = HomeNativeConfigMirror.planSync(
            desiredEnabled = false,
            nowMs = 1_000L,
            persisted = null,
            existingLocalContent = null,
        )
        val basePersisted = HomeNativeConfigMirror.MirrorVersion(base.updatedAt, base.enabled)
        val changed = HomeNativeConfigMirror.planSync(
            desiredEnabled = false,
            nowMs = 1_000L,
            persisted = basePersisted,
            existingLocalContent = base.content,
            storedUpdatedAt = base.updatedAt,
            desiredShareApp = true,
            desiredShortcutGlass = true,
            desiredDockFixedApps = true,
            desiredDockRecentApps = true,
        )
        assertEquals(base.updatedAt + 1L, changed.updatedAt)
        assertTrue(changed.shareApp)
        assertTrue(changed.shortcutGlass)
        assertTrue(changed.dockFixedApps)
        assertTrue(changed.dockRecentApps)
        assertTrue(changed.persistVersion)
        assertTrue(changed.localWriteNeeded)
        assertTrue(changed.content.contains("home_long_press_share_app=1\n"))
        assertTrue(changed.content.contains("home_shortcut_menu_soft_glass=1\n"))
        assertTrue(changed.content.contains("home_tablet_dock_unlock_apps=1\n"))
        assertTrue(changed.content.contains("home_tablet_dock_unlock_recents=1\n"))

        val steadyPersisted = HomeNativeConfigMirror.MirrorVersion(
            changed.updatedAt,
            changed.enabled,
            changed.drawerTitles,
            changed.hideReport,
            changed.shareApp,
            changed.shortcutGlass,
            changed.dockFixedApps,
            changed.dockRecentApps,
        )
        val steady = HomeNativeConfigMirror.planSync(
            desiredEnabled = false,
            nowMs = 2_000L,
            persisted = steadyPersisted,
            existingLocalContent = changed.content,
            storedUpdatedAt = changed.updatedAt,
            desiredShareApp = true,
            desiredShortcutGlass = true,
            desiredDockFixedApps = true,
            desiredDockRecentApps = true,
        )
        assertEquals(changed.updatedAt, steady.updatedAt)
        assertTrue(steady.reusedVersion)
        assertFalse(steady.persistVersion)
        assertFalse(steady.localWriteNeeded)
    }

    @Test
    fun newFeatureConflictAtSameVersionForcesNewerTimestamp() {
        val version = 5_000_000L
        val persisted = HomeNativeConfigMirror.MirrorVersion(version, false)
        val conflicting = HomeNativeConfigMirror.render(
            enabled = false,
            updatedAt = version,
            dockRecentApps = true,
        )
        val plan = HomeNativeConfigMirror.planSync(
            desiredEnabled = false,
            nowMs = 1_000L,
            persisted = persisted,
            existingLocalContent = conflicting,
            storedUpdatedAt = version,
        )
        assertEquals(version + 1L, plan.updatedAt)
        assertFalse(plan.reusedVersion)
        assertTrue(plan.persistVersion)
        assertTrue(plan.localWriteNeeded)
        assertFalse(plan.dockRecentApps)
    }

    @Test
    fun shortcutHideKeyTogglesAdvanceVersionAndSteadyStateIsReused() {
        val base = HomeNativeConfigMirror.planSync(
            desiredEnabled = false,
            nowMs = 1_000L,
            persisted = null,
            existingLocalContent = null,
        )
        val basePersisted = HomeNativeConfigMirror.MirrorVersion(base.updatedAt, base.enabled)
        val changedPlans = listOf(
            "home_shortcut_hide_app_details" to HomeNativeConfigMirror.planSync(
                desiredEnabled = false,
                nowMs = 1_000L,
                persisted = basePersisted,
                existingLocalContent = base.content,
                storedUpdatedAt = base.updatedAt,
                desiredHideAppDetails = true,
            ),
            "home_shortcut_hide_uninstall" to HomeNativeConfigMirror.planSync(
                desiredEnabled = false,
                nowMs = 1_000L,
                persisted = basePersisted,
                existingLocalContent = base.content,
                storedUpdatedAt = base.updatedAt,
                desiredHideUninstall = true,
            ),
            "home_shortcut_hide_small_window" to HomeNativeConfigMirror.planSync(
                desiredEnabled = false,
                nowMs = 1_000L,
                persisted = basePersisted,
                existingLocalContent = base.content,
                storedUpdatedAt = base.updatedAt,
                desiredHideSmallWindow = true,
            ),
            "home_shortcut_hide_split_screen" to HomeNativeConfigMirror.planSync(
                desiredEnabled = false,
                nowMs = 1_000L,
                persisted = basePersisted,
                existingLocalContent = base.content,
                storedUpdatedAt = base.updatedAt,
                desiredHideSplitScreen = true,
            ),
            "home_shortcut_hide_icon_size" to HomeNativeConfigMirror.planSync(
                desiredEnabled = false,
                nowMs = 1_000L,
                persisted = basePersisted,
                existingLocalContent = base.content,
                storedUpdatedAt = base.updatedAt,
                desiredHideIconSize = true,
            ),
            "home_shortcut_hide_edit" to HomeNativeConfigMirror.planSync(
                desiredEnabled = false,
                nowMs = 1_000L,
                persisted = basePersisted,
                existingLocalContent = base.content,
                storedUpdatedAt = base.updatedAt,
                desiredHideEdit = true,
            ),
            "home_shortcut_hide_delete" to HomeNativeConfigMirror.planSync(
                desiredEnabled = false,
                nowMs = 1_000L,
                persisted = basePersisted,
                existingLocalContent = base.content,
                storedUpdatedAt = base.updatedAt,
                desiredHideDelete = true,
            ),
        )
        for ((key, changed) in changedPlans) {
            assertEquals(base.updatedAt + 1L, changed.updatedAt)
            assertTrue(changed.persistVersion)
            assertTrue(changed.localWriteNeeded)
            assertFalse(changed.reusedVersion)
            assertTrue("$key=1", changed.content.contains("$key=1\n"))
        }

        val all = HomeNativeConfigMirror.planSync(
            desiredEnabled = false,
            nowMs = 1_000L,
            persisted = basePersisted,
            existingLocalContent = base.content,
            storedUpdatedAt = base.updatedAt,
            desiredHideAppDetails = true,
            desiredHideUninstall = true,
            desiredHideSmallWindow = true,
            desiredHideSplitScreen = true,
            desiredHideIconSize = true,
            desiredHideEdit = true,
            desiredHideDelete = true,
        )
        assertEquals(base.updatedAt + 1L, all.updatedAt)
        assertTrue(all.persistVersion)
        assertTrue(all.localWriteNeeded)
        val parsed = HomeNativeConfigMirror.parseExistingVersion(all.content)!!
        assertTrue(parsed.hideAppDetails)
        assertTrue(parsed.hideUninstall)
        assertTrue(parsed.hideSmallWindow)
        assertTrue(parsed.hideSplitScreen)
        assertTrue(parsed.hideIconSize)
        assertTrue(parsed.hideEdit)
        assertTrue(parsed.hideDelete)

        val steady = HomeNativeConfigMirror.planSync(
            desiredEnabled = false,
            nowMs = 2_000L,
            persisted = parsed,
            existingLocalContent = all.content,
            storedUpdatedAt = all.updatedAt,
            desiredHideAppDetails = true,
            desiredHideUninstall = true,
            desiredHideSmallWindow = true,
            desiredHideSplitScreen = true,
            desiredHideIconSize = true,
            desiredHideEdit = true,
            desiredHideDelete = true,
        )
        assertEquals(all.updatedAt, steady.updatedAt)
        assertTrue(steady.reusedVersion)
        assertFalse(steady.persistVersion)
        assertFalse(steady.localWriteNeeded)

        val toggledOff = HomeNativeConfigMirror.planSync(
            desiredEnabled = false,
            nowMs = 1_000L,
            persisted = parsed,
            existingLocalContent = all.content,
            storedUpdatedAt = all.updatedAt,
            desiredHideAppDetails = true,
            desiredHideUninstall = true,
            desiredHideSmallWindow = true,
            desiredHideSplitScreen = true,
            desiredHideIconSize = true,
            desiredHideEdit = true,
            desiredHideDelete = false,
        )
        assertEquals(all.updatedAt + 1L, toggledOff.updatedAt)
        assertFalse(toggledOff.hideDelete)
        assertFalse(toggledOff.reusedVersion)
        assertTrue(toggledOff.persistVersion)
        assertTrue(toggledOff.content.contains("home_shortcut_hide_delete=0\n"))
    }

    @Test
    fun tabletDockMirrorIsForcedOffOnPhoneAndFold() {
        val phone = HomeNativeConfigMirror.resolveDesiredTarget(
            enabled = true,
            drawerTitles = true,
            hideReport = true,
            shareApp = true,
            shortcutGlass = true,
            dockFixedAppsPref = true,
            dockRecentAppsPref = true,
            device = cn.ianzb.hyperrefine.hook.device.DeviceType.PHONE,
            hideAppDetails = true,
            hideUninstall = true,
            hideSmallWindow = true,
            hideSplitScreen = true,
            hideIconSize = true,
            hideEdit = true,
            hideDelete = true,
        )
        assertTrue(phone.shareApp)
        assertTrue(phone.shortcutGlass)
        assertFalse(phone.dockFixedApps)
        assertFalse(phone.dockRecentApps)
        assertTrue(phone.hideAppDetails)
        assertTrue(phone.hideUninstall)
        assertTrue(phone.hideSmallWindow)
        assertTrue(phone.hideSplitScreen)
        assertTrue(phone.hideIconSize)
        assertTrue(phone.hideEdit)
        assertTrue(phone.hideDelete)

        val fold = HomeNativeConfigMirror.resolveDesiredTarget(
            enabled = false,
            drawerTitles = false,
            hideReport = false,
            shareApp = false,
            shortcutGlass = false,
            dockFixedAppsPref = true,
            dockRecentAppsPref = true,
            device = cn.ianzb.hyperrefine.hook.device.DeviceType.FOLD,
            hideAppDetails = true,
            hideUninstall = true,
            hideSmallWindow = true,
            hideSplitScreen = true,
            hideIconSize = true,
            hideEdit = true,
            hideDelete = true,
        )
        assertFalse(fold.dockFixedApps)
        assertFalse(fold.dockRecentApps)
        assertTrue(fold.hideAppDetails)
        assertTrue(fold.hideUninstall)
        assertTrue(fold.hideSmallWindow)
        assertTrue(fold.hideSplitScreen)
        assertTrue(fold.hideIconSize)
        assertTrue(fold.hideEdit)
        assertTrue(fold.hideDelete)

        val pad = HomeNativeConfigMirror.resolveDesiredTarget(
            enabled = true,
            drawerTitles = true,
            hideReport = true,
            shareApp = true,
            shortcutGlass = true,
            dockFixedAppsPref = true,
            dockRecentAppsPref = true,
            device = cn.ianzb.hyperrefine.hook.device.DeviceType.PAD,
            hideAppDetails = true,
            hideUninstall = true,
            hideSmallWindow = true,
            hideSplitScreen = true,
            hideIconSize = true,
            hideEdit = true,
            hideDelete = true,
        )
        assertTrue(pad.shareApp)
        assertTrue(pad.shortcutGlass)
        assertTrue(pad.dockFixedApps)
        assertTrue(pad.dockRecentApps)
        assertTrue(pad.hideAppDetails)
        assertTrue(pad.hideUninstall)
        assertTrue(pad.hideSmallWindow)
        assertTrue(pad.hideSplitScreen)
        assertTrue(pad.hideIconSize)
        assertTrue(pad.hideEdit)
        assertTrue(pad.hideDelete)
        val padOff = HomeNativeConfigMirror.resolveDesiredTarget(
            enabled = false,
            drawerTitles = false,
            hideReport = false,
            shareApp = false,
            shortcutGlass = false,
            dockFixedAppsPref = false,
            dockRecentAppsPref = false,
            device = cn.ianzb.hyperrefine.hook.device.DeviceType.PAD,
        )
        assertFalse(padOff.dockFixedApps)
        assertFalse(padOff.dockRecentApps)
        assertFalse(padOff.hideAppDetails)
        assertFalse(padOff.hideUninstall)
        assertFalse(padOff.hideSmallWindow)
        assertFalse(padOff.hideSplitScreen)
        assertFalse(padOff.hideIconSize)
        assertFalse(padOff.hideEdit)
        assertFalse(padOff.hideDelete)
    }
}

private class FakeRootProcess(
    private val exits: Boolean,
    private val exitCode: Int = 0,
    output: String = "",
    private val outputReadDelayMs: Long = 0L,
    val events: MutableList<String> = mutableListOf(),
) : Process() {

    private val stdout = object : InputStream() {
        private val source = ByteArrayInputStream(output.toByteArray(Charsets.UTF_8))

        override fun read(): Int {
            events += "read"
            if (outputReadDelayMs > 0L) Thread.sleep(outputReadDelayMs)
            return source.read()
        }

        override fun close() {
            events += "closeInput"
        }
    }

    override fun getOutputStream(): OutputStream = ByteArrayOutputStream()

    override fun getInputStream(): InputStream {
        events += "getInputStream"
        return stdout
    }

    override fun getErrorStream(): InputStream = ByteArrayInputStream(ByteArray(0))

    override fun waitFor(): Int {
        if (!exits) throw IllegalStateException("process still running")
        return exitCode
    }

    override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
        events += "waitFor"
        return exits
    }

    override fun exitValue(): Int {
        if (!exits) throw IllegalStateException("process still running")
        return exitCode
    }

    override fun destroy() {
        events += "destroy"
    }

    override fun destroyForcibly(): Process {
        events += "destroyForcibly"
        return this
    }
}
