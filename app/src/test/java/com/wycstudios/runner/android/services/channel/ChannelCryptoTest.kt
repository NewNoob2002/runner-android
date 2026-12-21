package com.wycstudios.runner.android.services.channel

import cafe.cryptography.curve25519.CompressedRistretto
import cafe.cryptography.curve25519.Scalar
import com.wycstudios.runner.android.models.Fingerprint
import com.wycstudios.runner.android.models.companion.CompanionJson
import com.wycstudios.runner.android.models.companion.MAX_MESSAGE_SIZE
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ChannelCryptoTest {

    private fun readVector(name: String) = CompanionJson.parseToJsonElement(
        checkNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/companion/$name.json"))
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() },
    ).jsonObject

    private fun unhex(hex: String): ByteArray {
        require(hex.length % 2 == 0)
        return ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun testKeys(which: Int): NoiseKeys = when (which) {
        1 -> NoiseKeys(privateKey = ByteArray(32) { 1 }, fixedEphemeral = ByteArray(32) { 3 })
        2 -> NoiseKeys(privateKey = ByteArray(32) { 2 }, fixedEphemeral = ByteArray(32) { 4 })
        else -> error("unexpected key index")
    }

    private fun establishTransports(): Pair<NoiseTransport, NoiseTransport> {
        val (client, open) = ClientPair.startPin(testKeys(1), "012345", ByteArray(16) { 5 }, ByteArray(32) { 6 })
        val (host, reply) = HostPair.startPin(testKeys(2), "012345", open, ByteArray(32) { 7 })
        val finished = client.finish(reply, "test")
        val (ht, _) = host.finish(finished.pairFinishFrame)
        return finished.transport to ht
    }

    @Test
    fun cpaceMatchesAppendixB3VectorsByteForByte() {
        val v = readVector("cpace-b3")
        fun b(key: String) = unhex(v[key]!!.jsonPrimitive.content)

        val g = Cpace.generator(b("prs"), b("ci"), b("sid"))
        assertArrayEquals(b("g"), g.compress().toByteArray())

        val a = Cpace.create(b("prs"), b("ci"), b("sid"), b("ya"))
        val z = Cpace.create(b("prs"), b("ci"), b("sid"), b("yb"))
        assertArrayEquals(b("Ya"), a.share)
        assertArrayEquals(b("Yb"), z.share)

        val ada = "ADa".toByteArray(Charsets.UTF_8)
        val adb = "ADb".toByteArray(Charsets.UTF_8)
        assertArrayEquals(b("isk"), a.isk(z.share, b("sid"), initiator = true, ada = ada, adb = adb))
        assertArrayEquals(b("isk"), z.isk(a.share, b("sid"), initiator = false, ada = ada, adb = adb))

        // Verify scalar multiplication test vector from cpace-b3.json
        val scalar = Scalar.fromBytesModOrder(b("scalar"))
        val validPoint = CompressedRistretto(b("validPoint")).decompress()
        assertArrayEquals(b("validProduct"), validPoint.multiply(scalar).compress().toByteArray())

        for (invalid in v["invalidPoints"]!!.jsonArray) {
            val bad = unhex(invalid.jsonPrimitive.content)
            val err = runCatching { a.isk(bad, b("sid"), initiator = true) }.exceptionOrNull() as? ChannelException
            assertEquals(ChannelReject.BadHandshake, err?.reject)
        }
        for (bad in listOf(ByteArray(32) { 0 }, ByteArray(32) { -1 })) {
            val err = runCatching { a.isk(bad, b("sid"), initiator = true) }.exceptionOrNull() as? ChannelException
            assertEquals(ChannelReject.BadHandshake, err?.reject)
        }
        val zeroScalar = runCatching { Cpace.create("123456".toByteArray(), ByteArray(0), ByteArray(0), ByteArray(32)) }
        assertEquals(ChannelReject.BadHandshake, (zeroScalar.exceptionOrNull() as? ChannelException)?.reject)
        assertEquals("Cpace([redacted])", a.toString())
    }

    @Test
    fun channelMatchesRunnerCoreGoldenVectorsByteForByte() {
        val v = readVector("channel")
        val inputs = v["inputs"]!!.jsonObject
        val browserKeys = NoiseKeys(
            privateKey = unhex(inputs["browserStatic"]!!.jsonPrimitive.content),
            fixedEphemeral = unhex(inputs["browserEphemeral"]!!.jsonPrimitive.content),
        )
        val hostKeys = NoiseKeys(
            privateKey = unhex(inputs["hostStatic"]!!.jsonPrimitive.content),
            fixedEphemeral = unhex(inputs["hostEphemeral"]!!.jsonPrimitive.content),
        )
        val sid = unhex(inputs["sid"]!!.jsonPrimitive.content)
        val browserScalar = unhex(inputs["browserScalar"]!!.jsonPrimitive.content)
        val hostScalar = unhex(inputs["hostScalar"]!!.jsonPrimitive.content)
        val pin = inputs["pin"]!!.jsonPrimitive.content
        val wrongPin = inputs["wrongPin"]!!.jsonPrimitive.content
        val name = inputs["name"]!!.jsonPrimitive.content

        // 1. Pair handshake byte-for-byte
        val pairExpected = v["pair"]!!.jsonArray.map { it.jsonPrimitive.content }
        val (browserPair, pairFrame) = ClientPair.startPin(browserKeys, pin, sid, browserScalar)
        assertEquals(pairExpected[0], toHex(pairFrame))

        val (hostPair, replyFrame) = HostPair.startPin(hostKeys, pin, pairFrame, hostScalar)
        assertEquals(pairExpected[1], toHex(replyFrame))

        val browserFinished = browserPair.finish(replyFrame, name)
        assertEquals(pairExpected[2], toHex(browserFinished.pairFinishFrame))
        assertEquals(v["hostPublic"]!!.jsonPrimitive.content, toHex(browserFinished.hostPublicKey))

        val (hostTransport, peerIdentity) = hostPair.finish(browserFinished.pairFinishFrame)
        assertEquals(name, peerIdentity.name)
        assertEquals(v["browserPublic"]!!.jsonPrimitive.content, toHex(peerIdentity.publicKey))

        // Verify ISK & PSK
        val cpace = Cpace.create(pin.toByteArray(), PAIR_PROLOGUE, sid, browserScalar)
        val isk = cpace.isk(replyFrame.copyOfRange(1, 33), sid, initiator = true)
        assertEquals(v["isk"]!!.jsonPrimitive.content, toHex(isk))
        assertEquals(v["psk"]!!.jsonPrimitive.content, toHex(isk.copyOfRange(0, 32)))

        // 2. Records vectors byte-for-byte
        val recordsJson = v["records"]!!.jsonArray
        val browserTransport = browserFinished.transport
        val hostRecords = Records(hostTransport)
        val rec0Plain = unhex(recordsJson[0].jsonObject["plaintext"]!!.jsonPrimitive.content)
        val rec0Frame = ChannelFraming.frame(FrameKind.Data, browserTransport.writeMessage(rec0Plain))
        assertEquals(recordsJson[0].jsonObject["frame"]!!.jsonPrimitive.content, toHex(rec0Frame))
        assertNull(hostRecords.receive(rec0Frame))

        val rec1Plain = unhex(recordsJson[1].jsonObject["plaintext"]!!.jsonPrimitive.content)
        val rec1Frame = ChannelFraming.frame(FrameKind.Data, browserTransport.writeMessage(rec1Plain))
        assertEquals(recordsJson[1].jsonObject["frame"]!!.jsonPrimitive.content, toHex(rec1Frame))
        val assembledHello = hostRecords.receive(rec1Frame)
        assertNotNull(assembledHello)
        hostRecords.handled()
        assertNull(hostRecords.nextFrame())

        val rec2Plain = unhex(recordsJson[2].jsonObject["plaintext"]!!.jsonPrimitive.content)
        hostRecords.queue(rec2Plain.copyOfRange(1, rec2Plain.size))
        val rec2Frame = hostRecords.nextFrame()!!
        assertEquals(recordsJson[2].jsonObject["frame"]!!.jsonPrimitive.content, toHex(rec2Frame))
        val browserRecords = Records(browserTransport)
        assertArrayEquals(rec2Plain.copyOfRange(1, rec2Plain.size), browserRecords.receive(rec2Frame))

        // 3. Connect (Noise_IK) byte-for-byte
        val connectExpected = v["connect"]!!.jsonArray.map { it.jsonPrimitive.content }
        val (browserConnect, connectFrame) = ClientConnect.start(browserKeys, browserFinished.hostPublicKey)
        assertEquals(connectExpected[0], toHex(connectFrame))
        val hostConnect = HostConnect.accept(hostKeys, connectFrame) { it.contentEquals(peerIdentity.publicKey) }
        assertEquals(connectExpected[1], toHex(hostConnect.acceptFrame))
        val clientTransport2 = browserConnect.accept(hostConnect.acceptFrame)
        val sealed = ChannelFraming.frame(FrameKind.Data, clientTransport2.writeMessage(byteArrayOf(1, 77)))
        assertArrayEquals(byteArrayOf(1, 77), hostConnect.transport.readMessage(sealed.copyOfRange(1, sealed.size)))

        // 4. Wrong PIN vector
        val wrongExpected = v["wrongPin"]!!.jsonArray.map { it.jsonPrimitive.content }
        val (wb, wp) = ClientPair.startPin(browserKeys, wrongPin, sid, browserScalar)
        assertEquals(wrongExpected[0], toHex(wp))
        val (wh, wr) = HostPair.startPin(hostKeys, pin, wp, hostScalar)
        assertEquals(wrongExpected[1], toHex(wr))
        val wf = wb.finish(wr, name).pairFinishFrame
        assertEquals(wrongExpected[2], toHex(wf))
        val wrongErr = runCatching { wh.finish(wf) }.exceptionOrNull() as? ChannelException
        assertEquals(ChannelReject.WrongPin, wrongErr?.reject)
        assertEquals(wrongExpected[3], toHex(ChannelReject.WrongPin.frame()))

        // 5. Unknown device vector
        val unknownExpected = v["unknownDevice"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(unknownExpected[0], toHex(connectFrame))
        val unknownErr = runCatching { HostConnect.accept(hostKeys, connectFrame) { false } }.exceptionOrNull() as? ChannelException
        assertEquals(ChannelReject.UnknownDevice, unknownErr?.reject)
        assertEquals(unknownExpected[1], toHex(ChannelReject.UnknownDevice.frame()))

        // 6. Reject frames & route wrap/unwrap
        val rejects = v["rejects"]!!.jsonObject
        for (reject in ChannelReject.entries) {
            assertEquals(rejects[reject.reason]!!.jsonPrimitive.content, toHex(reject.frame()))
        }
        val route = v["route"]!!.jsonObject
        val chId = route["channel"]!!.jsonPrimitive.content.toUInt()
        val wrapped = ChannelFraming.wrap(chId, pairFrame)
        assertEquals(route["pair"]!!.jsonPrimitive.content, toHex(wrapped))
        val unwrapped = ChannelFraming.unwrap(wrapped)
        assertEquals(chId, unwrapped?.first)
        assertArrayEquals(pairFrame, unwrapped?.second)
        assertNull(ChannelFraming.unwrap(ByteArray(4)))
        assertNull(ChannelFraming.unwrap(ByteArray(5)))
    }

    @Test
    fun pairLinkChecksFingerprintBeforePairFinishAndSeparatesDomainFromPin() {
        val secret = "QkJCQkJCQkJCQkJCQkJCQg"
        val hostPub = X25519KeyPair.fromPrivateKey(testKeys(2).privateKey).publicKeyCopy()
        val expectedFp = Fingerprint.derive(hostPub)

        val (_, pinFrame) = ClientPair.startPin(testKeys(1), secret, ByteArray(16) { 5 }, ByteArray(32) { 6 })
        val (linkChannel, linkFrame) = SecureChannel.startPair(
            keys = testKeys(1),
            mode = PairMode.Link,
            secret = secret,
            deviceName = "Pixel",
            expectedHostFingerprint = expectedFp,
            sid = ByteArray(16) { 5 },
            scalar = ByteArray(32) { 6 },
        )
        assertEquals(FrameKind.Pair.code, pinFrame[0])
        assertEquals(FrameKind.PairLink.code, linkFrame[0])
        assertEquals(97, linkFrame.size)
        // Distinct prologue -> distinct CPace share even with identical inputs
        assertFalse(pinFrame.copyOfRange(17, 49).contentEquals(linkFrame.copyOfRange(17, 49)))

        // Cross-mode forgery is rejected immediately
        val forged = pinFrame.copyOf().also { it[0] = FrameKind.PairLink.code }
        assertTrue(runCatching { HostPair.startLink(testKeys(2), secret, forged, ByteArray(32) { 7 }) }.isFailure)

        // Matching fingerprint succeeds
        val (hostPair, reply) = HostPair.startLink(testKeys(2), secret, linkFrame, ByteArray(32) { 7 })
        val event = linkChannel.onFrame(reply) as ChannelEvent.Paired
        assertArrayEquals(hostPub, event.hostPublicKey)
        val (ht, identity) = hostPair.finish(event.pairFinishFrame)
        assertEquals("Pixel", identity.name)
        assertTrue(linkChannel.isEstablished)
        linkChannel.queueMessage("ping".toByteArray())
        val f = linkChannel.nextFrame()!!
        val hr = Records(ht)
        assertArrayEquals("ping".toByteArray(), hr.receive(f))

        // Omitting or supplying an invalid fingerprint for PairMode.Link is rejected immediately.
        val missingFp = runCatching {
            SecureChannel.startPair(
                keys = testKeys(1),
                mode = PairMode.Link,
                secret = secret,
                deviceName = "Pixel",
                expectedHostFingerprint = null,
            )
        }
        assertTrue(missingFp.exceptionOrNull() is ChannelException)
        val invalidFp = runCatching {
            ClientPair.startLink(
                keys = testKeys(1),
                secret = secret,
                expectedHostFingerprint = "not-a-valid-fp",
            )
        }
        assertTrue(invalidFp.exceptionOrNull() is ChannelException)

        // Mismatched fingerprint aborts BEFORE producing pairFinish
        val (mismatchChannel, mismatchOpen) = SecureChannel.startPair(
            keys = testKeys(1),
            mode = PairMode.Link,
            secret = secret,
            deviceName = "Pixel",
            expectedHostFingerprint = "0000 0000 0000 0000 0000",
            sid = ByteArray(16) { 5 },
            scalar = ByteArray(32) { 6 },
        )
        val (_, hostReply) = HostPair.startLink(testKeys(2), secret, mismatchOpen, ByteArray(32) { 7 })
        try {
            mismatchChannel.onFrame(hostReply)
            fail("Expected HostFingerprintMismatchException")
        } catch (err: HostFingerprintMismatchException) {
            assertEquals("0000 0000 0000 0000 0000", err.expectedFingerprint)
            assertEquals(expectedFp, err.actualFingerprint)
            assertFalse(mismatchChannel.isEstablished)
        }
    }

    @Test
    fun plaintextRejectNeverWipesSavedKeysAndRedactsDebug() {
        val hostPub = X25519KeyPair.fromPrivateKey(testKeys(2).privateKey).publicKeyCopy()
        val (channel, _) = SecureChannel.startConnect(testKeys(1), hostPub)
        val event = channel.onFrame(ChannelReject.UnknownDevice.frame()) as ChannelEvent.Rejected
        assertEquals(ChannelReject.UnknownDevice, event.reject)
        assertEquals("unknownDevice", event.rawReason)
        assertFalse(event.wipesSavedKeys)
        assertFalse(channel.isEstablished)
        assertEquals("SecureChannel([redacted])", channel.toString())
        assertEquals("NoiseKeys([redacted])", testKeys(1).toString())
    }

    @Test
    fun creditFlowControl1MiBReassemblyCapAnd768KiBInFlightCap() {
        val (bt, ht) = establishTransports()
        val sender = Records(bt)
        val receiver = Records(ht)

        val message = ByteArray(MAX_MESSAGE_SIZE) { 42 }
        sender.queue(message)
        assertTrue(runCatching { sender.queue(byteArrayOf(0)) }.isFailure)
        assertTrue(runCatching { Records(establishTransports().first).queue(ByteArray(MAX_MESSAGE_SIZE + 1)) }.isFailure)

        val firstBatch = mutableListOf<ByteArray>()
        while (true) {
            val f = sender.nextFrame() ?: break
            firstBatch.add(f)
        }
        assertTrue(sender.sending)
        assertEquals(0, sender.sendCredit)
        for (f in firstBatch) {
            assertNull(receiver.receive(f))
        }

        val creditFrame = receiver.nextFrame()!!
        sender.receive(creditFrame)
        assertTrue(sender.sendCredit > 0)

        var received: ByteArray? = null
        while (true) {
            val f = sender.nextFrame() ?: break
            receiver.receive(f)?.let { received = it }
        }
        assertArrayEquals(message, received)
        assertFalse(sender.sending)
        receiver.handled()
        sender.receive(receiver.nextFrame()!!)
        assertEquals(INITIAL_CREDIT, sender.sendCredit)

        // Verify 768 KiB in-flight frame cost cap with tiny frames
        val (tinySenderTransport, tinyPeerTransport) = establishTransports()
        val tinySender = Records(tinySenderTransport)
        var cost = 0
        var count = 0
        while (true) {
            if (!tinySender.sending) tinySender.queue(byteArrayOf(42, 42, 42))
            val frame = tinySender.nextFrame() ?: break
            cost += frame.size + 64
            count++
            tinyPeerTransport.readMessage(frame.copyOfRange(1, frame.size))
        }
        assertTrue(tinySender.sendCredit > 0)
        assertTrue(cost <= MAX_IN_FLIGHT)
        assertTrue(cost + 85 > MAX_IN_FLIGHT)
        assertTrue(count > 9000)

        // Verify 1 MiB reassembly cap rejects overflow
        val (ovSender, ovReceiverTransport) = establishTransports()
        val ovReceiver = Records(ovReceiverTransport)
        var rejected = false
        for (i in 0 until 17) {
            val part = ByteArray(MAX_RECORD_BODY + 1)
            part[0] = 0
            val enc = ChannelFraming.frame(FrameKind.Data, ovSender.writeMessage(part))
            val res = runCatching { ovReceiver.receive(enc) }
            if (res.isFailure) {
                rejected = true
                break
            }
            while (ovReceiver.nextFrame() != null) {}
        }
        assertTrue("Expected receiver to reject >1 MiB reassembly", rejected)

        // Verify 64 KiB batched credit return threshold
        val (c64Sender, c64ReceiverTransport) = establishTransports()
        val c64Receiver = Records(c64ReceiverTransport)
        val half = ByteArray(32 * 1024 + 1).also { it[0] = 0 }
        val f1 = ChannelFraming.frame(FrameKind.Data, c64Sender.writeMessage(half))
        assertNull(c64Receiver.receive(f1))
        assertNull(c64Receiver.nextFrame())
        val f2 = ChannelFraming.frame(FrameKind.Data, c64Sender.writeMessage(half))
        assertNull(c64Receiver.receive(f2))
        val grant = c64Receiver.nextFrame()!!
        val grantPlain = c64Sender.readMessage(grant.copyOfRange(1, grant.size))
        assertArrayEquals(byteArrayOf(2, 0, 1, 0, 0), grantPlain)
    }
}
