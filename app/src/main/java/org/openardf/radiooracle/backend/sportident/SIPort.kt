/*
 * MIT License
 *
 * Copyright (c) 2025 Pavel Kolský
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package org.openardf.radiooracle.backend.sportident

import android.util.Log
import com.felhr.usbserial.UsbSerialDevice
import com.felhr.usbserial.UsbSerialInterface
import org.openardf.radiooracle.backend.DataProcessor
import org.openardf.radiooracle.backend.logging.DebugLog
import org.openardf.radiooracle.backend.room.entity.Race
import org.openardf.radiooracle.shared.device.SIReaderState
import org.openardf.radiooracle.shared.device.SIReaderStatus
import org.openardf.radiooracle.backend.sportident.SIConstants.GET_SI_CARD8_9_SIAC
import org.openardf.radiooracle.backend.sportident.SIConstants.GET_SYSTEM_INFO
import org.openardf.radiooracle.backend.sportident.SIConstants.READ_WRITE_TIMEOUT
import org.openardf.radiooracle.backend.sportident.SIConstants.SI_CARD10_11_SIAC_MAX_PUNCHES
import org.openardf.radiooracle.backend.sportident.SIConstants.SI_CARD10_11_SIAC_SERIES
import org.openardf.radiooracle.backend.sportident.SIConstants.SI_CARD5
import org.openardf.radiooracle.backend.sportident.SIConstants.SI_CARD6
import org.openardf.radiooracle.backend.sportident.SIConstants.SI_CARD8_9_SIAC
import org.openardf.radiooracle.backend.sportident.SIConstants.SI_CARD8_MAX_PUNCHES
import org.openardf.radiooracle.backend.sportident.SIConstants.SI_CARD8_SERIES
import org.openardf.radiooracle.backend.sportident.SIConstants.SI_CARD9_MAX_PUNCHES
import org.openardf.radiooracle.backend.sportident.SIConstants.SI_CARD9_SERIES
import org.openardf.radiooracle.backend.sportident.SIConstants.SI_CARD_10_11_SIAC_MIN_NUMBER
import org.openardf.radiooracle.backend.sportident.SIConstants.SI_CARD_PCARD_MAX_PUNCHES
import org.openardf.radiooracle.backend.sportident.SIConstants.SI_CARD_PCARD_SERIES
import org.openardf.radiooracle.backend.sportident.SIConstants.SI_CARD_REMOVED
import org.openardf.radiooracle.backend.sportident.SIConstants.ZERO
import org.openardf.radiooracle.shared.sportident.SportIdentCardReadoutParser
import org.openardf.radiooracle.shared.sportident.SportIdentCardBlock
import org.openardf.radiooracle.shared.sportident.SportIdentCardBlockParser
import org.openardf.radiooracle.shared.sportident.SportIdentCommandResult
import org.openardf.radiooracle.shared.sportident.SportIdentFrame
import org.openardf.radiooracle.shared.sportident.SportIdentFrameParser
import org.openardf.radiooracle.shared.sportident.SportIdentStationInfo
import org.openardf.radiooracle.shared.sportident.SportIdentStationBackupSnapshot
import org.openardf.radiooracle.shared.sportident.SportIdentStationMode
import org.openardf.radiooracle.shared.sportident.SportIdentTimeSyncCommandStep
import org.openardf.radiooracle.shared.sportident.SportIdentOwnerNameWriteRequest
import org.openardf.radiooracle.shared.sportident.SportIdentOwnerReadFixture
import org.openardf.radiooracle.shared.sportident.SportIdentOwnerReadVerification
import org.openardf.radiooracle.shared.sportident.SportIdentOwnerWriteTransaction
import org.openardf.radiooracle.shared.sportident.SportIdentOwnerWriteWordCountPolicy
import org.openardf.radiooracle.shared.sportident.SportIdentSi8OwnerWriteRehearsal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.lang.Integer.min
import java.util.UUID
import org.openardf.radiooracle.shared.sportident.diagnosticHex
import java.time.DateTimeException
import java.time.LocalTime
import kotlin.experimental.and

class SIPort(
    private val port: UsbSerialDevice,
    private val dataProcessor: DataProcessor = DataProcessor.get(),
    private val ownerRecoveryStore: AndroidSportIdentOwnerRecoveryStore
) {

    private val msgCache: ArrayList<ByteArray> = ArrayList()
    private val stationAccessMutex = Mutex()
    private var extendedMode =
        false                            //  Marks if station uses SI extended mode
    private var serialNo: Int = 0                           //  Serial number of the SI station
    private var stationCodeNumber: Int? = null
    private var stationModeCode: Int? = null
    private var lastReadCardId: Int? = null
    private var diagnosticReadId: String? = null
    private var waitingForRaceLogged = false
    private val cardCommandReader = AndroidSportIdentCardCommandReader(
        writeCommand = { command, payload ->
            writeMsg(command, payload, extendedMode) == 0
        },
        readChunk = ::readPortChunk,
        cacheUnexpectedFrame = ::enqueueCache
    )
    // Presence probes treat an absent card as normal. A separate one-attempt
    // reader avoids normal card-read retries and warning logs for that state.
    private val ownerPresenceProbeReader = AndroidSportIdentCardCommandReader(
        writeCommand = { command, payload ->
            writeMsg(command, payload, extendedMode) == 0
        },
        readChunk = ::readPortChunk,
        cacheUnexpectedFrame = ::enqueueCache,
        maxAttempts = 1
    )
    private val commandTransport = object : AndroidSportIdentCommandTransport {
        override fun sendWakePulse(): Boolean {
            val sent = port.syncWrite(byteArrayOf(SIConstants.WAKEUP), TIME_SYNC_TIMEOUT_MS) == 1
            DebugLog.debug("SI", "Station wake pulse sent=$sent")
            return sent
        }

        override fun sendCommand(step: SportIdentTimeSyncCommandStep): SportIdentCommandResult {
            val commandHex = (step.command.toInt() and 0xff)
                .toString(16)
                .padStart(2, '0')
                .uppercase()
            DebugLog.debug(
                "SI",
                "Station command send label=${step.label} command=0x$commandHex"
            )
            if (writeMsg(step.command, step.payload, extended = true) != 0) {
                DebugLog.warn(
                    "SI",
                    "Station command write failed label=${step.label} command=0x$commandHex"
                )
                return SportIdentCommandResult.NoReply
            }

            val reply = readMsg(TIME_SYNC_TIMEOUT_MS, step.command)
            if (reply == null) {
                DebugLog.warn(
                    "SI",
                    "Station command timed out label=${step.label} command=0x$commandHex"
                )
                return SportIdentCommandResult.NoReply
            }
            if (reply.size == 1 && reply[0] == SIConstants.NAK) {
                DebugLog.warn(
                    "SI",
                    "Station command negatively acknowledged label=${step.label} " +
                        "command=0x$commandHex"
                )
                return SportIdentCommandResult.NegativeAcknowledgement
            }
            val frame = SportIdentFrameParser.firstFrame(
                bytes = reply,
                commandFilter = step.command,
                requireValidCrc = true
            )
            if (frame == null) {
                DebugLog.warn(
                    "SI",
                    "Station command returned invalid frame label=${step.label} " +
                        "command=0x$commandHex bytes=${reply.size}"
                )
                return SportIdentCommandResult.NoReply
            }
            DebugLog.debug(
                "SI",
                "Station command reply label=${step.label} command=0x$commandHex " +
                    "dataBytes=${frame.data.size}"
            )
            return SportIdentCommandResult.Reply(frame)
        }
    }
    private val timeSyncController = AndroidSportIdentTimeSyncController(
        transport = commandTransport,
        readerStationInfo = ::connectedStationInfo
    )
    private val stationBackupController = AndroidSportIdentStationBackupController(
        transport = commandTransport,
        readerStationInfo = ::connectedStationInfo
    )

    /**
     * Stores the temp readout data
     */
    data class CardData(
        var cardType: Byte,
        var siNumber: Int,
        var checkTime: SITime? = null,
        var startTime: SITime? = null,
        var finishTime: SITime? = null,
        var cardName: String? = null,
        var punchData: ArrayList<PunchData>
    )

    /**
     * Stores the temp punch data
     */
    data class PunchData(var siCode: Int, var siTime: SITime)

    fun workJob(): Job {
        val job = CoroutineScope(Dispatchers.IO).launch {

            while (true) {
                delay(SIConstants.PERIOD)

                stationAccessMutex.withLock {
                    if (dataProcessor.currentState.value!!.siReaderState.status == SIReaderStatus.DISCONNECTED && probeDevice()) {
                        setStatusConnected()
                    }
                    if (dataProcessor.currentState.value!!.siReaderState.status != SIReaderStatus.DISCONNECTED) {
                        val currentRace = dataProcessor.currentState.value!!.currentRace
                        if (currentRace != null) {
                            waitingForRaceLogged = false
                            readCardOnce(currentRace)
                        } else if (!waitingForRaceLogged) {
                            waitingForRaceLogged = true
                            DebugLog.warn("SI", "Reader connected but no race is selected; card readout is paused")
                        }
                    }
                }
            }
        }
        return job
    }

    suspend fun inspectTimeSyncStation(refreshBattery: Boolean): AndroidSportIdentTimeSyncInspection =
        stationAccessMutex.withLock {
            ensureConnectedForTimeSync()
            DebugLog.info("SI", "Inspecting SPORTident station clock")
            timeSyncController.inspectDownloadStation(refreshBattery).also { inspection ->
                DebugLog.info(
                    "SI",
                    "Station clock inspected serial=${inspection.stationInfo.serialNumber} " +
                        "deltaMs=${inspection.stationMinusComputerMillis} " +
                        "coupled=${inspection.requiresCoupledStation}"
                )
            }
        }

    suspend fun syncTime(
        writeEnabled: Boolean,
        putStationToSleepAfterSync: Boolean,
        expectedStationSerialNumber: Int,
        eraseStationHistory: Boolean = false
    ): AndroidSportIdentTimeSyncResult =
        stationAccessMutex.withLock {
            ensureConnectedForTimeSync()
            DebugLog.info(
                "SI",
                "Starting confirmed SPORTident time sync sleepAfter=$putStationToSleepAfterSync"
            )
            try {
                timeSyncController.syncTime(
                    writeEnabled = writeEnabled,
                    putStationToSleepAfterSync = putStationToSleepAfterSync,
                    expectedStationSerialNumber = expectedStationSerialNumber,
                    eraseStationHistory = eraseStationHistory
                ).also { result ->
                    DebugLog.info(
                        "SI",
                        "Station time sync complete serial=${result.stationInfo.serialNumber} " +
                            "deltaMs=${result.confirmedStationMinusComputerMillis} attempts=${result.attempts} " +
                            "sleepConfirmed=${result.stationPowerStateWrite?.confirmed}"
                    )
                }
            } catch (error: Throwable) {
                DebugLog.error(
                    "SI",
                    "Station time sync failed: ${error.message ?: error::class.simpleName}"
                )
                throw error
            }
        }

    suspend fun sleepStation(
        writeEnabled: Boolean,
        expectedStationSerialNumber: Int
    ): AndroidSportIdentStationPowerStateWriteResult =
        stationAccessMutex.withLock {
            ensureConnectedForStationMaintenance()
            timeSyncController.sleepStation(writeEnabled, expectedStationSerialNumber)
        }

    suspend fun readStationBackup(
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): SportIdentStationBackupSnapshot =
        stationAccessMutex.withLock {
            ensureConnectedForStationMaintenance()
            DebugLog.info("SI", "Starting read-only SPORTident station backup download")
            try {
                stationBackupController.readBackup(onProgress).also { snapshot ->
                    DebugLog.info(
                        "SI",
                        "Station backup read complete serial=${snapshot.stationInfo.serialNumber} " +
                            "records=${snapshot.records.size} " +
                            "unreadable=${snapshot.unreadableRecordAddresses.size} " +
                            "overflowed=${snapshot.metadata.overflowed}"
                    )
                }
            } catch (error: Throwable) {
                DebugLog.error(
                    "SI",
                    "Station backup read failed: ${error.message ?: error::class.simpleName}"
                )
                throw error
            }
        }

    /**
     * Owns the station mutex for the lifetime of the Card Tools screen.
     * Continuous ownership prevents maintenance insertions from leaking into
     * normal race readout and incorrectly producing duplicate-card dialogs.
     */
    suspend fun monitorCardInspections(
        initiallySeatedCardNumber: Int? = null,
        onPresenceChanged: (AndroidSportIdentCardPresenceState) -> Unit,
        onInspection: (AndroidSportIdentCardInspection) -> Unit,
        onReadError: (Throwable) -> Unit
    ) = stationAccessMutex.withLock {
        ensureConnectedForStationMaintenance()
        var seatedCardNumber = initiallySeatedCardNumber
        onPresenceChanged(
            if (seatedCardNumber == null) {
                AndroidSportIdentCardPresenceState.NOT_PRESENT
            } else {
                AndroidSportIdentCardPresenceState.PRESENT
            }
        )
        DebugLog.info("SI", "Android card-tool monitoring session started")
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                seatedCardNumber?.let { cardNumber ->
                    awaitTargetCardRemovalUntilCancelled(cardNumber)
                    seatedCardNumber = null
                    onPresenceChanged(AndroidSportIdentCardPresenceState.NOT_PRESENT)
                }

                val cardData = waitForMaintenanceCardInsertUntilCancelled()
                seatedCardNumber = cardData.siNumber
                onPresenceChanged(AndroidSportIdentCardPresenceState.READING)
                setStatusReading(cardData.siNumber)
                try {
                    val inspection = readMaintenanceCardInspection(cardData)
                    require(inspection.owner.siNumber == cardData.siNumber) {
                        "The inserted and downloaded SI-card numbers differ."
                    }
                    writeAck()
                    DebugLog.info(
                        "SI",
                        "Owner inspection complete id=${inspection.owner.siNumber} " +
                            "family=${inspection.owner.family.label} " +
                            "punches=${inspection.controlPunchCount}"
                    )
                    onInspection(inspection)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    DebugLog.error(
                        "SI",
                        "Owner inspection failed: ${error.message ?: error::class.simpleName}"
                    )
                    onReadError(error)
                } finally {
                    setStatusConnected()
                    onPresenceChanged(AndroidSportIdentCardPresenceState.PRESENT)
                }
            }
        } finally {
            setStatusConnected()
            DebugLog.info("SI", "Android card-tool monitoring session stopped")
        }
    }

    suspend fun writeOwnerNames(
        request: SportIdentOwnerNameWriteRequest,
        expectedBefore: SportIdentOwnerReadFixture,
        onInstruction: (AndroidSportIdentOwnerWriteInstruction) -> Unit = {}
    ): AndroidSportIdentOwnerWriteResult = stationAccessMutex.withLock {
        ensureConnectedForStationMaintenance()
        require(request.stationNumber == serialNo && expectedBefore.stationNumber == serialNo) {
            "The owner-name request does not match the connected station."
        }
        val transaction = SportIdentOwnerWriteTransaction<Unit, AndroidSportIdentCardPresenceResult>(
            withFreshRead = { activeRequest, onReady ->
                val expectedBlock0 = SportIdentOwnerReadVerification.blockBytes(expectedBefore, 0)
                val requiresRemoval =
                    AndroidSportIdentOwnerWritePreflight.prepareFreshInsertionBoundary(
                        probeCurrentCard = {
                            probeOwnerCardPresence(expectedBlock0)
                        },
                        discardQueuedCardEvents = ::discardQueuedCardEvents
                    )
                DebugLog.debug(
                    "SI",
                    "Owner-write preflight card=${activeRequest.cardNumber} " +
                        "requiresRemoval=$requiresRemoval"
                )
                if (requiresRemoval) {
                    onInstruction(AndroidSportIdentOwnerWriteInstruction.REMOVE_FOR_WRITE)
                    check(awaitTargetCardRemoval(activeRequest.cardNumber)) {
                        "The inspected SI-Card8 was not removed before the write preflight timed out."
                    }
                }
                onInstruction(AndroidSportIdentOwnerWriteInstruction.INSERT_FOR_WRITE)
                val cardData = waitForMaintenanceCardInsert()
                onInstruction(AndroidSportIdentOwnerWriteInstruction.KEEP_INSERTED_FOR_WRITE)
                val fresh = readMaintenanceCardInspection(cardData)
                writeAck()
                val raw = requireNotNull(fresh.si8RawRead) {
                    "The freshly inserted card is not a complete SI-Card8 read."
                }
                require(
                    cardData.siNumber == activeRequest.cardNumber &&
                        fresh.owner.siNumber == activeRequest.cardNumber
                ) { "The freshly inserted SI-Card8 is not the inspected card." }
                AndroidSportIdentOwnerWritePreflight.requireUnchangedTarget(
                    activeRequest,
                    expectedBefore,
                    raw
                )
                val rehearsal = SportIdentSi8OwnerWriteRehearsal(
                    activeRequest,
                    requireNotNull(stationCodeNumber),
                    raw
                )
                onReady(Unit, rehearsal, raw)
            },
            recoveryStore = ownerRecoveryStore,
            checkPresence = { _, expectedBlock0 ->
                probeOwnerCardPresence(expectedBlock0)
            },
            isMatchingPresence = {
                it == AndroidSportIdentCardPresenceResult.MATCHING_BLOCK
            },
            exchangeWords = { _, rehearsal ->
                onInstruction(AndroidSportIdentOwnerWriteInstruction.KEEP_INSERTED_FOR_WRITE)
                AndroidSportIdentOwnerWordTransport(
                    writeFrame = { frame ->
                        port.syncWrite(frame, READ_WRITE_TIMEOUT) == frame.size
                    },
                    readReply = ::readMsg
                ).exchange(rehearsal)
            },
            verifyReadback = { _, rehearsal ->
                verifyOwnerWriteReadback(rehearsal, onInstruction)
            },
            wordCountPolicy = SportIdentOwnerWriteWordCountPolicy.AnySupportedShape
        )
        val outcome = transaction.execute(request)
        check(outcome.verified) {
            "The SI-Card8 owner write stopped without verification: ${outcome.stopReason}."
        }
        AndroidSportIdentOwnerWriteResult(requireNotNull(outcome.comparison))
    }

    private fun probeOwnerCardPresence(
        expectedBlock0: ByteArray
    ): AndroidSportIdentCardPresenceResult {
        val reply = ownerPresenceProbeReader.read(
            command = GET_SI_CARD8_9_SIAC,
            payload = byteArrayOf(0),
            expectedReplyBytes = CARD_BLOCK_REPLY_BYTES
        ).reply ?: return AndroidSportIdentCardPresenceResult.NO_REPLY
        val frame = SportIdentFrameParser.firstFrame(
            reply,
            commandFilter = GET_SI_CARD8_9_SIAC,
            requireValidCrc = true
        ) ?: return AndroidSportIdentCardPresenceResult.INVALID_REPLY
        val block = SportIdentCardBlockParser.si8Or9OrSiacBlock(0, frame)
            ?: return AndroidSportIdentCardPresenceResult.INVALID_REPLY
        return if (block.data.contentEquals(expectedBlock0)) {
            AndroidSportIdentCardPresenceResult.MATCHING_BLOCK
        } else {
            AndroidSportIdentCardPresenceResult.DIFFERENT_BLOCK
        }
    }

    private fun discardQueuedCardEvents() {
        val discarded = msgCache.count(::isCardLifecycleMessage)
        msgCache.removeAll(::isCardLifecycleMessage)
        if (discarded > 0) {
            DebugLog.info(
                "SI",
                "Discarded $discarded card lifecycle event(s) before the owner-write removal prompt"
            )
        }
    }

    private fun isCardLifecycleMessage(message: ByteArray): Boolean =
        message.size > 1 && when (message[1]) {
            SI_CARD5, SI_CARD6, SI_CARD8_9_SIAC, SI_CARD_REMOVED -> true
            else -> false
        }

    suspend fun acknowledgeOwnerWriteRecovery(
        fresh: SportIdentOwnerReadFixture,
        observedFirstName: String,
        observedLastName: String
    ) = stationAccessMutex.withLock {
        ensureConnectedForStationMaintenance()
        ownerRecoveryStore.acknowledge(fresh, observedFirstName, observedLastName)
    }

    fun ownerWriteRecoveryState(): AndroidSportIdentOwnerRecoveryState =
        ownerRecoveryStore.load()

    private fun verifyOwnerWriteReadback(
        rehearsal: SportIdentSi8OwnerWriteRehearsal,
        onInstruction: (AndroidSportIdentOwnerWriteInstruction) -> Unit
    ): org.openardf.radiooracle.shared.sportident.SportIdentSi8OwnerWritePlanComparison? {
        onInstruction(AndroidSportIdentOwnerWriteInstruction.REMOVE_FOR_READ_BACK)
        if (!awaitTargetCardRemoval(rehearsal.targetCardNumber)) {
            rehearsal.stopForMissingReadback()
            return null
        }
        onInstruction(AndroidSportIdentOwnerWriteInstruction.INSERT_FOR_READ_BACK)
        val cardData = waitForMaintenanceCardInsert()
        onInstruction(AndroidSportIdentOwnerWriteInstruction.KEEP_INSERTED_FOR_READ_BACK)
        val fresh = runCatching { readMaintenanceCardInspection(cardData) }.getOrElse {
            rehearsal.rejectReadback()
            return null
        }
        writeAck()
        val raw = fresh.si8RawRead
        if (
            cardData.siNumber != rehearsal.targetCardNumber ||
                fresh.owner.siNumber != rehearsal.targetCardNumber ||
                raw == null
        ) {
            rehearsal.rejectReadback()
            return null
        }
        return rehearsal.compareIndependentRead(raw)
    }

    private fun awaitTargetCardRemoval(expectedCardNumber: Int): Boolean {
        val deadline = android.os.SystemClock.elapsedRealtime() + MAINTENANCE_CARD_WAIT_MS
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            val reply = readMsg(READ_WRITE_TIMEOUT) ?: continue
            if (reply.size >= 9 && reply[1] == SI_CARD_REMOVED) {
                val cardNumber =
                    (byteToUnsignedInt(reply[5]) shl 24) or
                        (byteToUnsignedInt(reply[6]) shl 16) or
                        (byteToUnsignedInt(reply[7]) shl 8) or
                        byteToUnsignedInt(reply[8])
                if (cardNumber == expectedCardNumber) return true
            }
        }
        return false
    }

    private suspend fun awaitTargetCardRemovalUntilCancelled(expectedCardNumber: Int) {
        while (true) {
            currentCoroutineContext().ensureActive()
            val reply = readMsg(READ_WRITE_TIMEOUT)
            currentCoroutineContext().ensureActive()
            if (reply != null && removedCardNumber(reply) == expectedCardNumber) return
        }
    }

    private fun ensureConnectedForTimeSync() {
        ensureConnectedForStationMaintenance()
    }

    private fun ensureConnectedForStationMaintenance() {
        check(
            dataProcessor.currentState.value?.siReaderState?.status in
                setOf(SIReaderStatus.CONNECTED, SIReaderStatus.CARD_READ)
        ) {
            "Connect a ready SPORTident download station before using station tools."
        }
    }

    private fun waitForMaintenanceCardInsert(): CardData {
        val deadline = android.os.SystemClock.elapsedRealtime() + MAINTENANCE_CARD_WAIT_MS
        val cardData = CardData(ZERO, 0, punchData = ArrayList())
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            if (waitForCardInsert(cardData)) return cardData
        }
        error("No fresh SI-card insertion was detected. Remove and reinsert the card.")
    }

    private suspend fun waitForMaintenanceCardInsertUntilCancelled(): CardData {
        val cardData = CardData(ZERO, 0, punchData = ArrayList())
        while (true) {
            currentCoroutineContext().ensureActive()
            if (waitForCardInsert(cardData)) return cardData
            currentCoroutineContext().ensureActive()
        }
    }

    private fun removedCardNumber(reply: ByteArray): Int? {
        if (reply.size < 9 || reply[1] != SI_CARD_REMOVED) return null
        return (byteToUnsignedInt(reply[5]) shl 24) or
            (byteToUnsignedInt(reply[6]) shl 16) or
            (byteToUnsignedInt(reply[7]) shl 8) or
            byteToUnsignedInt(reply[8])
    }

    private fun readMaintenanceCardInspection(cardData: CardData): AndroidSportIdentCardInspection {
        val station = connectedStationInfo()
        return when (cardData.cardType) {
            SI_CARD5 -> {
                val reply = requireNotNull(readCardCommandReply(
                    cardData,
                    cardFamilyLabel(cardData.cardType),
                    "owner-inspection",
                    SIConstants.GET_SI_CARD5,
                    null,
                    SI5_REPLY_BYTES
                )) { "The SI-Card5 read did not complete." }
                AndroidSportIdentCardInspectionAssembler.fromSi5(station, reply)
            }

            SI_CARD6 -> {
                val blocks = listOf(0, 1, 6, 7, 2, 3, 4, 5).map { blockNumber ->
                    readCardBlock(cardData, SIConstants.GET_SI_CARD6, blockNumber)
                }
                AndroidSportIdentCardInspectionAssembler.fromSi6(station, blocks)
            }

            SI_CARD8_9_SIAC -> {
                val block0 = readCardBlock(cardData, GET_SI_CARD8_9_SIAC, 0)
                val series = block0.data[24].toInt() and 0x0f
                val additional = if (series == 15) (1..7).toList() else listOf(1)
                val blocks = listOf(block0) + additional.map { blockNumber ->
                    readCardBlock(cardData, GET_SI_CARD8_9_SIAC, blockNumber)
                }
                AndroidSportIdentCardInspectionAssembler.fromSi8OrNewer(station, blocks)
            }

            else -> error("This SI-card family is not supported by the connected station.")
        }
    }

    private fun readCardBlock(
        cardData: CardData,
        command: Byte,
        blockNumber: Int
    ): SportIdentCardBlock {
        val reply = requireNotNull(readCardCommandReply(
            cardData = cardData,
            family = cardFamilyLabel(cardData.cardType),
            stage = "block=$blockNumber",
            command = command,
            payload = byteArrayOf(blockNumber.toByte()),
            expectedReplyBytes = CARD_BLOCK_REPLY_BYTES
        )) { "SI-card block $blockNumber could not be read." }
        val frame = requireNotNull(SportIdentFrameParser.firstFrame(
            reply,
            commandFilter = command,
            requireValidCrc = true
        )) { "SI-card block $blockNumber returned an invalid frame." }
        return requireNotNull(when (command) {
            SIConstants.GET_SI_CARD6 -> SportIdentCardBlockParser.si6Block(blockNumber, frame)
            GET_SI_CARD8_9_SIAC -> SportIdentCardBlockParser.si8Or9OrSiacBlock(blockNumber, frame)
            else -> null
        }) { "SI-card block $blockNumber returned an invalid payload." }
    }

    private fun connectedStationInfo(): SportIdentStationInfo {
        check(serialNo > 0) { "SPORTident download station information is unavailable." }
        return SportIdentStationInfo(
            serialNumber = serialNo,
            extendedMode = extendedMode,
            stationCodeNumber = stationCodeNumber,
            stationModeCode = stationModeCode
        )
    }


    private fun waitForCardInsert(cardData: CardData): Boolean {

        val reply: ByteArray? = readMsg(READ_WRITE_TIMEOUT)
        if (reply != null && reply.size >= 9) {
            when (reply[1]) {
                SI_CARD5, SI_CARD6, SI_CARD8_9_SIAC -> {
                    cardData.siNumber =
                        (byteToUnsignedInt(reply[6]) shl 16) + (byteToUnsignedInt(reply[7]) shl 8) + byteToUnsignedInt(
                            reply[8]
                        )
                    cardData.cardType = reply[1]
                    Log.d("SI", "Got card inserted event (CardID: " + cardData.siNumber + ")")
                    DebugLog.info("SI", "Card inserted id=${cardData.siNumber}")
                    return true
                }

                SI_CARD_REMOVED -> {
                    val tmpCardId =
                        (byteToUnsignedInt(reply[5]) shl 24) + (byteToUnsignedInt(reply[6]) shl 16) + (byteToUnsignedInt(
                            reply[7]
                        ) shl 8) + byteToUnsignedInt(reply[8])
                }

                else -> {
                    Log.d("SI", "Got unknown command waiting for card inserted event")
                    DebugLog.debug("SI", "Unknown command while waiting for card insert command=${reply[1]}")
                }
            }
        }
        return false
    }

    /**
     * Attempts to read out the data from the SI card, based on the cardType
     */
    private suspend fun readCardOnce(race: Race) {
        val cardData = CardData(ZERO, 0, punchData = ArrayList())
        var valid = false

        if (waitForCardInsert(cardData)) {
            diagnosticReadId = UUID.randomUUID().toString()
            DebugLog.sportIdent("READ_BEGIN monotonicMs=${android.os.SystemClock.elapsedRealtime()} read=$diagnosticReadId si=${cardData.siNumber} type=${cardData.cardType} " +
                "race=${race.id} stationSerial=$serialNo stationCode=$stationCodeNumber stationMode=$stationModeCode extended=$extendedMode")
            try {
                setStatusReading(cardData.siNumber)

                when (cardData.cardType) {
                    SI_CARD5 -> valid = card5Readout(cardData)
                    SI_CARD6 -> valid = card6Readout(cardData)
                    SI_CARD8_9_SIAC -> valid = card89SiacReadout(cardData)
                }

                //If the readout was valid, process the data further
                if (valid) {
                    val stored = dataProcessor.processCardDataForCurrentRaceOrSeries(cardData, race) == true
                    if (stored) {
                        lastReadCardId = cardData.siNumber
                        DebugLog.info(
                            "SI",
                            "Card read stored id=${cardData.siNumber} punches=${cardData.punchData.size}"
                        )
                        setStatusRead(cardData.siNumber)
                    } else {
                        DebugLog.warn("SI", "Card read ignored id=${cardData.siNumber}")
                        setStatusConnected()
                    }
                } else {
                    DebugLog.warn("SI", "Card read failed id=${cardData.siNumber}")
                    setStatusError(cardData.siNumber)
                }
                DebugLog.sportIdent("READ_END read=$diagnosticReadId si=${cardData.siNumber} valid=$valid punches=${cardData.punchData.size}")
            } catch (error: Exception) {
                DebugLog.sportIdent("READ_EXCEPTION read=$diagnosticReadId ${error.stackTraceToString().take(8192)}")
                throw error
            } finally {
                diagnosticReadId = null
            }
        }
    }

    private fun readCardCommandReply(
        cardData: CardData,
        family: String,
        stage: String,
        command: Byte,
        payload: ByteArray?,
        expectedReplyBytes: Int
    ): ByteArray? {
        val result = cardCommandReader.read(
            command = command,
            payload = payload,
            expectedReplyBytes = expectedReplyBytes,
            diagnostics = { lines ->
                val context = "read=$diagnosticReadId si=${cardData.siNumber} family=$family stage=$stage"
                lines.forEach { DebugLog.sportIdent("$context $it") }
            }
        )
        result.attempts.forEachIndexed { index, attempt ->
            attempt.failure?.let { failure ->
                val retrying = index < result.attempts.lastIndex
                DebugLog.warn(
                    "SI",
                    "Card command failed id=${cardData.siNumber} family=$family stage=$stage " +
                        "command=${hexByte(command)} attempt=${attempt.attemptNumber} " +
                        "reason=$failure retrying=$retrying"
                )
            }
        }
        if (result.reply != null && result.attempts.size > 1) {
            DebugLog.info(
                "SI",
                "Card command recovered id=${cardData.siNumber} family=$family stage=$stage " +
                    "attempts=${result.attempts.size}"
            )
        }
        return result.reply
    }

    private fun cardFamilyLabel(cardType: Byte): String = when (cardType) {
        SI_CARD5 -> "SI5"
        SI_CARD6 -> "SI6"
        SI_CARD8_9_SIAC -> "SI8_9_SIAC"
        else -> "UNKNOWN"
    }

    private fun hexByte(value: Byte): String =
        "0x" + (value.toInt() and 0xff).toString(16).padStart(2, '0').uppercase()

    /**
     * Write the given message using the SI protocol
     */
    private fun writeMsg(command: Byte, data: ByteArray?, extended: Boolean): Int {
        val dataLen = data?.size ?: 0

        val size: Int = if (extended) {
            dataLen + 7
        } else {
            dataLen + 4
        }

        val buffer = ByteArray(size)
        buffer[0] = SIConstants.WAKEUP
        buffer[1] = SIConstants.STX
        buffer[2] = command

        if (extended) {
            buffer[3] = dataLen.toByte()
            data?.let { System.arraycopy(it, 0, buffer, 4, it.size) }
            val crc = calcSICrc(dataLen + 2, buffer.copyOfRange(2, buffer.size))
            buffer[dataLen + 4] = (crc and 0xff00 shr 8).toByte()
            buffer[dataLen + 5] = (crc and 0xff).toByte()
            buffer[dataLen + 6] = SIConstants.ETX
        } else {
            data?.let { System.arraycopy(it, 0, buffer, 3, it.size) }
            buffer[dataLen + 3] = SIConstants.ETX
        }

        val writtenBytes = port.syncWrite(buffer, READ_WRITE_TIMEOUT)
        if (diagnosticReadId != null) DebugLog.sportIdent(
            "TX_WIRE read=$diagnosticReadId written=$writtenBytes bytes=${buffer.size} hex=${buffer.diagnosticHex()}")
        return if (writtenBytes == buffer.size) 0 else -1
    }

    private fun writeAck(): Int {
        val buffer = ByteArray(4)
        buffer[0] = 0xff.toByte()
        buffer[1] = SIConstants.STX
        buffer[2] = SIConstants.ACK
        buffer[3] = SIConstants.ETX

        val writtenBytes = port.syncWrite(buffer, READ_WRITE_TIMEOUT)
        if (diagnosticReadId != null) DebugLog.sportIdent(
            "TX_WIRE read=$diagnosticReadId written=$writtenBytes bytes=${buffer.size} hex=${buffer.diagnosticHex()}")
        return if (writtenBytes == buffer.size) 0 else -1
    }

    fun writeNak(): Int {
        val buffer = ByteArray(4)
        buffer[0] = 0xff.toByte()
        buffer[1] = SIConstants.STX
        buffer[2] = SIConstants.NAK
        buffer[3] = SIConstants.ETX
        val writtenBytes = port.syncWrite(buffer, READ_WRITE_TIMEOUT)
        if (diagnosticReadId != null) DebugLog.sportIdent(
            "TX_WIRE read=$diagnosticReadId written=$writtenBytes bytes=${buffer.size} hex=${buffer.diagnosticHex()}")
        return if (writtenBytes == buffer.size) 0 else -1
    }

    private fun enqueueCache(buffer: ByteArray) {
        msgCache.add(buffer)
    }

    private fun readPortChunk(timeoutMillis: Int): ByteArray {
        val buffer = ByteArray(CARD_READ_BUFFER_BYTES)
        val bytesRead = port.syncRead(buffer, timeoutMillis)
        return if (bytesRead > 0) {
            buffer.copyOfRange(0, bytesRead)
        } else {
            ByteArray(0)
        }
    }


    private fun readMsg(timeout: Int): ByteArray? {
        return this.readMsg(timeout, ZERO)
    }

    private fun readMsg(timeout: Int, filter: Byte): ByteArray? {
        var bufferSize = 0
        var tmpBuffer: ByteArray? = dequeueCache(filter)
        var tmpBufferIndex = 0
        var bytesRead = 0
        var eof = false
        var dle = false

        //Check for cached message
        if (tmpBuffer != null) {
            return tmpBuffer
        }

        // Try to read all bytes from port
        val buffer = ByteArray(4096)
        tmpBuffer = ByteArray(4096)
        do {
            if (tmpBufferIndex >= bytesRead) {
                bytesRead = port.syncRead(tmpBuffer, timeout)
                if (bytesRead <= 0) {
                    break
                }
                tmpBufferIndex = 0
            }
            val incByte = tmpBuffer[tmpBufferIndex++]
            if (!(bufferSize == 0 && incByte == 0xff.toByte()) &&
                !(bufferSize == 0 && incByte == ZERO) &&
                !(bufferSize == 1 && incByte == SIConstants.STX)
            ) {
                buffer[bufferSize++] = incByte
            }

            // Check if we have received a NAK
            if (bufferSize == 1 && incByte == SIConstants.NAK) {
                eof = true
            }

            // If we have got to message type
            if (bufferSize > 1) {
                // If the command is in extended range
                if (byteToUnsignedInt(buffer[1]) > 0x80) {
                    if (bufferSize > 2 && bufferSize >= byteToUnsignedInt(buffer[2]) + 6) {
                        eof = true
                        // TODO check crc
                    }
                } else {
                    // If last char was a DLE, just continue
                    if (dle) {
                        dle = false
                    } else if (incByte == SIConstants.DLE) {
                        dle = true
                    } else if (incByte == SIConstants.ETX) {
                        eof = true
                    }
                }
            }

            // Check if message should be cached
            if (eof && filter != ZERO && bufferSize > 1 && filter != buffer[1]) {
                enqueueCache(buffer.copyOfRange(0, bufferSize))
                eof = false
                dle = false
                bufferSize = 0
            }
        } while (!eof)
        return if (eof && bufferSize > 0) {
            buffer.copyOfRange(0, bufferSize)
        } else {
            null
        }
    }

    private fun dequeueCache(filter: Byte): ByteArray? {
        for (i in msgCache.indices) {
            if (filter == ZERO || msgCache[i][1] == filter) {
                return msgCache.removeAt(i)
            }
        }
        return null
    }

    private fun byteToUnsignedInt(inByte: Byte): Int {
        return inByte.toInt() and 0xff
    }

    private fun probeDevice(): Boolean {
        var ret = false
        var msg: ByteArray
        var reply: ByteArray?

        //Set the serial ports parameters

        try {
            port.syncOpen()
            port.setDataBits(UsbSerialInterface.DATA_BITS_8)
            port.setParity(UsbSerialInterface.PARITY_NONE)
            port.setFlowControl(UsbSerialInterface.FLOW_CONTROL_OFF)

            // Start with determining baud rate
            port.setBaudRate(SIConstants.BAUDRATE_HIGH)

        } catch (e: Exception) {
            Log.e("SI", "Failed to set parameters on USB serial port" + e.message)
            DebugLog.error("SI", "Failed to set USB serial parameters: ${e.message}")
            return false
        }

        msg = byteArrayOf(0x4d)
        writeMsg(0xf0.toByte(), msg, true)
        reply = readMsg(1000, 0xf0.toByte())

        if (reply == null || reply.isEmpty()) {
            Log.d("SI", "No response on high baud rate mode, trying low baud rate")
            DebugLog.debug("SI", "No high-baud response; trying low baud")
            port.setBaudRate(SIConstants.BAUDRATE_LOW)
        }

        writeMsg(0xf0.toByte(), msg, true)
        reply = readMsg(1000, 0xf0.toByte())

        if (reply != null && reply.isNotEmpty()) {
            Log.d("SI", "Unit responded, reading device info")
            DebugLog.debug("SI", "Station responded; reading device info")
            msg = byteArrayOf(ZERO, 0x75)
            writeMsg(GET_SYSTEM_INFO, msg, true)
            reply = readMsg(6000, GET_SYSTEM_INFO)

            //Long info response
            if (reply != null && reply.size >= 124) {
                Log.d("SI", "Got device info response")

                extendedMode =
                    (reply[122] and SIConstants.EXTENDED_MODE).compareTo(SIConstants.EXTENDED_MODE) == 0
                serialNo =
                    ((byteToUnsignedInt(reply[6]) shl 24) + (byteToUnsignedInt(reply[7]) shl 16)
                            + (byteToUnsignedInt(reply[8]) shl 8) + byteToUnsignedInt(reply[9]))
                stationCodeNumber = byteToUnsignedInt(reply[4])
                stationModeCode = byteToUnsignedInt(reply[23])
                DebugLog.info(
                    "SI",
                    "Station connected serial=$serialNo extended=$extendedMode " +
                        "stationCodeNumber=$stationCodeNumber " +
                        "stationModeCode=$stationModeCode " +
                        "mode=${stationModeCode?.let(SportIdentStationMode::labelForModeCode)}"
                )
                ret = true
            }

            //Short info response
            else {
                Log.d("SI", "Invalid device info response, trying short info")

                msg = byteArrayOf(ZERO, 0x07)
                writeMsg(GET_SYSTEM_INFO, msg, extendedMode)
                reply = readMsg(6000, GET_SYSTEM_INFO)

                if (reply != null && reply.size >= 10) {
                    Log.d("SI", "Got device info response")

                    extendedMode = false
                    serialNo =
                        ((byteToUnsignedInt(reply[6]) shl 24) + (byteToUnsignedInt(reply[7]) shl 16) + (byteToUnsignedInt(
                            reply[8]
                        ) shl 8) + byteToUnsignedInt(reply[9]))
                    stationCodeNumber = byteToUnsignedInt(reply[4])
                    stationModeCode = null
                    DebugLog.info(
                        "SI",
                        "Station connected serial=$serialNo extended=$extendedMode " +
                            "stationCodeNumber=$stationCodeNumber"
                    )
                    ret = true
                }
            }
        }

        if (!ret) {
            DebugLog.warn("SI", "Station probe failed")
            port.syncClose()
        }
        return ret
    }

    /**
     * This function calculates the SportIdent CRC
     */
    private fun calcSICrc(uiCount: Int, pucDat: ByteArray): Int {
        var uiTmp1: Int
        var uiVal: Int
        var pucDatIndex = 0
        if (uiCount < 2) return 0
        uiTmp1 = pucDat[pucDatIndex++].toInt()
        uiTmp1 = (uiTmp1 shl 8) + pucDat[pucDatIndex++]
        if (uiCount == 2) return uiTmp1
        for (iTmp in uiCount shr 1 downTo 1) {
            if (iTmp > 1) {
                uiVal = pucDat[pucDatIndex++].toInt()
                uiVal = (uiVal shl 8) + pucDat[pucDatIndex++]
            } else {
                if (uiCount and 1 == 1) {
                    uiVal = pucDat[pucDatIndex].toInt()
                    uiVal = uiVal shl 8
                } else {
                    uiVal = 0
                }
            }
            for (uiTmp in 0..15) {
                if (uiTmp1 and 0x8000 == 0x8000) {
                    uiTmp1 = uiTmp1 shl 1
                    if (uiVal and 0x8000 == 0x8000) uiTmp1++
                    uiTmp1 = uiTmp1 xor SIConstants.POLYNOM
                } else {
                    uiTmp1 = uiTmp1 shl 1
                    if (uiVal and 0x8000 == 0x8000) uiTmp1++
                }
                uiVal = uiVal shl 1
            }
        }
        return uiTmp1 and 0xffff
    }

    private fun card5Readout(cardData: CardData): Boolean {
        val family = cardFamilyLabel(cardData.cardType)
        val reply = readCardCommandReply(
            cardData = cardData,
            family = family,
            stage = "payload",
            command = SIConstants.GET_SI_CARD5,
            payload = null,
            expectedReplyBytes = SI5_REPLY_BYTES
        )
        val parsed = reply != null && card5EntryParse(reply, cardData)
        if (parsed) {
            writeAck()
            return true
        }
        return false
    }

    private fun card5EntryParse(data: ByteArray, cardData: CardData): Boolean {
        var ret = false
        var offset = 0
        if (data.size == 136) {
            // Start at data part
            offset += 5

            // Get card number
            if (data[offset + 6] == ZERO || data[offset + 6].toInt() == 0x01) {
                cardData.siNumber =
                    (byteToUnsignedInt(data[offset + 4]) shl 8) + byteToUnsignedInt(
                        data[offset + 5]
                    )
            } else if (byteToUnsignedInt(data[offset + 6]) < 5) {
                cardData.siNumber =
                    byteToUnsignedInt(data[offset + 6]) * 100000 + (byteToUnsignedInt(
                        data[offset + 4]
                    ) shl 8) + byteToUnsignedInt(data[offset + 5])

            } else {
                cardData.siNumber =
                    (byteToUnsignedInt(data[offset + 6]) shl 16) + (byteToUnsignedInt(
                        data[offset + 4]
                    ) shl 8) + byteToUnsignedInt(data[offset + 5])
            }

            // Check if START/FINISH punches exist

            cardData.startTime =
                if (data[offset + 19] != SIConstants.NULL && data[offset + 20] != SIConstants.NULL) {
                    SITime(
                        ((byteToUnsignedInt(data[offset + 19]) shl 8) + byteToUnsignedInt(
                            data[offset + 20]
                        )).toLong()
                    )
                } else null

            cardData.finishTime =
                if (data[offset + 21] != SIConstants.NULL && data[offset + 22] != SIConstants.NULL) {
                    SITime(
                        ((byteToUnsignedInt(data[offset + 21]) shl 8) + byteToUnsignedInt(
                            data[offset + 22]
                        )).toLong()
                    )
                } else null
            cardData.checkTime =
                if (data[offset + 25] != SIConstants.NULL && data[offset + 26] != SIConstants.NULL) {
                    SITime(
                        ((byteToUnsignedInt(data[offset + 25]) shl 8) + byteToUnsignedInt(
                            data[offset + 26]
                        )).toLong()
                    )
                } else null

            val punchCount = byteToUnsignedInt(data[offset + 23]) - 1
            run {
                var i = 0
                while (i < punchCount && i < 30) {
                    val punch = PunchData(0, SITime())
                    val baseOffset = offset + 32 + i / 5 * 16 + 1 + 3 * (i % 5)
                    punch.siCode = byteToUnsignedInt(data[baseOffset])
                    punch.siTime = SITime(
                        ((byteToUnsignedInt(data[baseOffset + 1]) shl 8) + byteToUnsignedInt(
                            data[baseOffset + 2]
                        )).toLong()
                    )
                    cardData.punchData.add(punch)
                    i++
                }
            }
            //Read additional punches
            for (i in 30 until punchCount) {
                val punch = PunchData(0, SITime())
                val baseOffset = offset + 32 + (i - 30) * 16
                punch.siCode = data[baseOffset].toInt()
                punch.siTime = SITime()
                cardData.punchData.add(punch)
            }
            ret = true
        }
        return ret
    }

    private fun card6Readout(cardData: CardData): Boolean {
        val family = cardFamilyLabel(cardData.cardType)
        val reply = ByteArray(7 * 128)
        val msg = byteArrayOf(ZERO)
        val blocks = byteArrayOf(0, 6, 7, 2, 3, 4, 5)
        var i = 0
        while (i < 7) {

            msg[0] = blocks[i]
            val tmpReply = readCardCommandReply(
                cardData = cardData,
                family = family,
                stage = "block=${byteToUnsignedInt(blocks[i])}",
                command = SIConstants.GET_SI_CARD6,
                payload = msg,
                expectedReplyBytes = CARD_BLOCK_REPLY_BYTES
            )
            if (tmpReply == null || tmpReply.size != CARD_BLOCK_REPLY_BYTES) {
                return false
            }
            System.arraycopy(tmpReply, 6, reply, i * 128, 128)
            if (i > 0) {
                if (tmpReply[124] == SIConstants.NULL && tmpReply[125] == SIConstants.NULL &&
                    tmpReply[126] == SIConstants.NULL && tmpReply[127] == SIConstants.NULL
                ) {
                    break   // Stop reading, no more punches
                }
            }
            i++
        }
        val parsed = card6EntryParse(reply, cardData)
        if (parsed) {
            writeAck()
            return true
        }
        return false
    }

    private fun card6EntryParse(data: ByteArray, cardData: CardData): Boolean {
        cardData.cardName = SportIdentCardReadoutParser.parseFixedCardHolder(data)?.displayName
        cardData.siNumber =
            byteToUnsignedInt(data[10]) shl 24 or (byteToUnsignedInt(data[11]) shl 16) or (byteToUnsignedInt(
                data[12]
            ) shl 8) or byteToUnsignedInt(data[13])

        //Parse the special punches
        val checkPunch = parseNewPunch(data.copyOfRange(28, 32))
        val startPunch = parseNewPunch(data.copyOfRange(24, 28))
        val finishPunch = parseNewPunch(data.copyOfRange(20, 24))

        if (checkPunch != null) {
            cardData.checkTime = checkPunch.siTime
        }

        if (startPunch != null) {
            cardData.startTime = startPunch.siTime
        }

        if (finishPunch != null) {
            cardData.finishTime = finishPunch.siTime
        }

        //Parse the regular punches
        val punches: Int = min(data[18].toInt(), 192)       //TODO: verify

        for (i in 0 until punches) {
            val tmpPunchData = parseNewPunch(
                data.copyOfRange(128 + 4 * i, 128 + 4 * i + 4)
            )

            if (tmpPunchData != null) {
                cardData.punchData.add(tmpPunchData)
            } else {
                //Failed to parse a punchData
                return false
            }
        }

        return true
    }

    private fun card89SiacReadout(cardData: CardData): Boolean {
        val family = cardFamilyLabel(cardData.cardType)
        //Request the first block with service data
        val msg = byteArrayOf(ZERO)
        val reply: ByteArray

        var tmpReply = readCardCommandReply(
            cardData = cardData,
            family = family,
            stage = "block=0",
            command = GET_SI_CARD8_9_SIAC,
            payload = msg,
            expectedReplyBytes = CARD_BLOCK_REPLY_BYTES
        )

        if (tmpReply == null || tmpReply.size != CARD_BLOCK_REPLY_BYTES) {
            return false
        }

        //Proceed with punch data blocks
        var nextBlock = 1
        var blockCount = 1

        //Check if the card is SIAC - if so, adjust the blocks size
        if (cardData.siNumber >= SI_CARD_10_11_SIAC_MIN_NUMBER) {
            nextBlock = 4
            blockCount = 7       //(tmpReply[22] + 31) / 32
        }
        reply = ByteArray(128 * (1 + blockCount))
        System.arraycopy(tmpReply, 6, reply, 0, 128)

        var i = nextBlock

        //Read the punch data blocks from the device
        while (i <= blockCount) {
            msg[0] = i.toByte() //Request a block by number
            tmpReply = readCardCommandReply(
                cardData = cardData,
                family = family,
                stage = "block=$i",
                command = GET_SI_CARD8_9_SIAC,
                payload = msg,
                expectedReplyBytes = CARD_BLOCK_REPLY_BYTES
            )

            if (tmpReply == null || tmpReply.size != CARD_BLOCK_REPLY_BYTES) {
                // EMIT card read failed
                return false
            }
            System.arraycopy(tmpReply, 6, reply, (i - nextBlock + 1) * 128, 128)
            i++
        }

        //Parse the punchData and return status
        val parsed = card9EntryParse(reply, cardData)
        return if (parsed) {
            writeAck()
            true
        } else {
            false
        }
    }

    private fun card9EntryParse(data: ByteArray, cardData: CardData): Boolean {
        cardData.siNumber =
            byteToUnsignedInt(data[25]) shl 16 or (byteToUnsignedInt(data[26]) shl 8) or byteToUnsignedInt(
                data[27]
            )

        val series = data[24].toInt() and SI_CARD10_11_SIAC_SERIES
        cardData.cardName = SportIdentCardReadoutParser.parseSemicolonCardHolder(data, series)?.displayName

        //Parse the special punches
        val checkPunch = parseNewPunch(data.copyOfRange(8, 12))
        val startPunch = parseNewPunch(data.copyOfRange(12, 16))
        val finishPunch = parseNewPunch(data.copyOfRange(16, 20))

        if (checkPunch != null) {
            cardData.checkTime = checkPunch.siTime
        }

        if (startPunch != null) {
            cardData.startTime = startPunch.siTime
        }

        if (finishPunch != null) {
            cardData.finishTime = finishPunch.siTime
        }

        when (series) {
            SI_CARD8_SERIES -> {
                //Determine number of punches by reading the pointer
                val punches: Int = min(
                    data[22].toInt(),
                    SI_CARD8_MAX_PUNCHES
                )

                //Go through all the punches and parse them
                for (i in 0 until punches) {
                    val tmpPunch = parseNewPunch(
                        data.copyOfRange(34 * 4 + 4 * i, 34 * 4 + 4 * i + 4)
                    )
                    if (tmpPunch != null) {
                        cardData.punchData.add(tmpPunch)
                    } else {
                        return false
                    }
                }
            }

            SI_CARD9_SERIES -> {
                //Determine number of punches by reading the pointer
                val punches: Int = min(
                    data[22].toInt(),
                    SI_CARD9_MAX_PUNCHES
                )

                //Go through all the punches and parse them
                for (i in 0 until punches) {
                    val tmpPunch = parseNewPunch(
                        data.copyOfRange(14 * 4 + 4 * i, 14 * 4 + 4 * i + 4)
                    )
                    if (tmpPunch != null) {
                        cardData.punchData.add(tmpPunch)
                    } else {
                        return false
                    }
                }
            }

            SI_CARD_PCARD_SERIES -> {
                //Determine number of punches by reading the pointer
                val punches: Int = min(
                    data[22].toInt(),
                    SI_CARD_PCARD_MAX_PUNCHES
                )

                //Go through all the punches and parse them
                for (i in 0 until punches) {
                    val tmpPunch = parseNewPunch(
                        data.copyOfRange(44 * 4 + 4 * i, 44 * 4 + 4 * i + 4)
                    )
                    if (tmpPunch != null) {
                        cardData.punchData.add(tmpPunch)
                    } else {
                        return false
                    }
                }
            }

            SI_CARD10_11_SIAC_SERIES -> {

                //Determine number of punches by reading the pointer
                val punches: Int = min(
                    data[22].toInt(),
                    SI_CARD10_11_SIAC_MAX_PUNCHES
                )

                //Go through all the punches and parse them
                for (i in 0 until punches) {
                    val tmpPunch: PunchData? =
                        parseNewPunch(
                            data.copyOfRange(128 + 4 * i, 128 + 4 * i + 4)
                        )

                    if (tmpPunch != null) {
                        cardData.punchData.add(tmpPunch)
                    } else {
                        return false

                    }
                }
            }
        }

        return true
    }

    /**
     * Parses the given data into a PunchData object
     * @param data - The data read from the SI card
     * @return Parsed PunchData object, or null if invalid
     */
    private fun parseNewPunch(data: ByteArray): PunchData? {
        val punchData = PunchData(0, SITime())

        if (data[0] == SIConstants.NULL && data[1] == SIConstants.NULL && data[2] == SIConstants.NULL && data[3] == SIConstants.NULL) {
            return null
        }
        punchData.siCode =
            byteToUnsignedInt(data[1]) + 256 * (byteToUnsignedInt(data[0]) shr 6 and 0x03)
        punchData.siTime.setDayOfWeek((data[0].toInt() shr 1 and 0x07))

        //TODO: Set week
        // punchData.siTime.setWeek(byteToUnsignedInt(data[0]) shr 4)

        //Read and parse the seconds
        val seconds =
            (byteToUnsignedInt(data[2]) shl 8 or byteToUnsignedInt(data[3])).toLong()

        try {
            punchData.siTime.setTime(LocalTime.ofSecondOfDay(seconds))
        } catch (dateE: DateTimeException) {
            Log.d(
                "SI",
                "Invalid punch time - Code: ${punchData.siCode} Seconds: $seconds"
            )
            return null
        }

        //Check the HALF_DAY offset
        if (data[0].toInt() and 0x01 == 0x01) {
            punchData.siTime.addHalfDay()
        }
        return punchData
    }

    // STATUS BAR
    private fun setStatusConnected() {
        dataProcessor.updateReaderState(
            SIReaderState(
                SIReaderStatus.CONNECTED,
                serialNo,
                null, lastReadCardId,
                stationCodeNumber,
                stationModeCode
            )
        )
    }

    private fun setStatusReading(cardNo: Int) {
        dataProcessor.updateReaderState(
            SIReaderState(
                SIReaderStatus.READING,
                serialNo,
                cardNo, lastReadCardId,
                stationCodeNumber,
                stationModeCode
            )
        )
    }

    private fun setStatusError(cardNo: Int) {
        dataProcessor.updateReaderState(
            SIReaderState(
                SIReaderStatus.ERROR,
                serialNo,
                cardNo, lastReadCardId,
                stationCodeNumber,
                stationModeCode
            )
        )
    }

    private fun setStatusRead(cardNo: Int) {
        dataProcessor.updateReaderState(
            SIReaderState(
                SIReaderStatus.CARD_READ,
                serialNo,
                cardNo, lastReadCardId,
                stationCodeNumber,
                stationModeCode
            )
        )
    }

    companion object {
        private const val CARD_READ_BUFFER_BYTES = 4_096
        private const val SI5_REPLY_BYTES = 136
        private const val CARD_BLOCK_REPLY_BYTES = 137
        private const val TIME_SYNC_TIMEOUT_MS = 1_200
        // Match the desktop hardware window so normal remove/reinsert handling
        // does not turn a successful one-shot write into avoidable recovery.
        private const val MAINTENANCE_CARD_WAIT_MS = 60_000L
    }
}
