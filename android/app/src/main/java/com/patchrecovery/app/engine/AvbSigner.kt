package com.patchrecovery.app.engine

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAKeyGenParameterSpec
import java.security.spec.X509EncodedKeySpec

/**
 * Pure-Kotlin AVB v2 `SHA256_RSA4096` hash-footer signer compatible with AOSP `avbtool`.
 */
object AvbSigner {

    private const val AVB_MAGIC = "AVB0"
    private const val FOOTER_MAGIC = "AVBf"
    private const val FOOTER_SIZE = 64
    private const val HEADER_SIZE = 256
    private const val BLOCK_SIZE = 4096
    private const val ALGORITHM_SHA256_RSA4096 = 2
    private const val HASH_DESCRIPTOR_TAG = 2L
    private const val HASH_DESCRIPTOR_SIZE = 132 // 72 + 60 reserved
    private const val KEY_BITS = 4096
    private const val SIGNATURE_SIZE = 512
    private const val HASH_SIZE = 32
    private const val RELEASE_STRING = "avbtool 1.2.0"

    /**
     * Loads an existing RSA-4096 keypair from [keyDir] or generates and persists a new one.
     */
    fun loadOrCreateKeyPair(keyDir: File): KeyPair {
        val privFile = File(keyDir, "phh_pkcs8.der")
        val pubFile = File(keyDir, "phh_x509.der")
        if (privFile.exists() && pubFile.exists()) {
            val kf = KeyFactory.getInstance("RSA")
            val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes()))
            val pub = kf.generatePublic(X509EncodedKeySpec(pubFile.readBytes()))
            return KeyPair(pub, priv)
        }
        keyDir.mkdirs()
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(RSAKeyGenParameterSpec(KEY_BITS, RSAKeyGenParameterSpec.F4), SecureRandom())
        val pair = kpg.generateKeyPair()
        privFile.writeBytes(pair.private.encoded)
        pubFile.writeBytes(pair.public.encoded)
        return pair
    }

    /**
     * Strips any existing AVB footer from [imageFile] and appends a signed AVB v2 hash footer.
     */
    fun addHashFooter(
        imageFile: File,
        partitionName: String,
        targetPartitionSize: Long,
        keyPair: KeyPair
    ) {
        val rawLength = imageFile.length()
        val originalImageSize = stripExistingFooterIfPresent(imageFile, rawLength)

        val salt = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val digest = computeSaltedSha256(imageFile, originalImageSize, salt)

        val descriptorBytes = encodeHashDescriptor(
            imageSize = originalImageSize,
            partitionName = partitionName,
            salt = salt,
            digest = digest
        )
        val encodedPubKey = encodeAvbRsaPublicKey(keyPair.public as RSAPublicKey)

        val descriptorsPadded = padToMultiple(descriptorBytes, 64)
        val pubKeyPadded = padToMultiple(encodedPubKey, 64)
        val auxData = descriptorsPadded + pubKeyPadded

        val authBlockSize = roundToMultiple(HASH_SIZE + SIGNATURE_SIZE, 64) // 576
        val headerBytes = encodeVbMetaHeader(
            authBlockSize = authBlockSize.toLong(),
            auxBlockSize = auxData.size.toLong(),
            publicKeyOffset = descriptorsPadded.size.toLong(),
            publicKeySize = encodedPubKey.size.toLong(),
            descriptorsSize = descriptorBytes.size.toLong()
        )

        val dataToSign = headerBytes + auxData
        val headerAndAuxHash = MessageDigest.getInstance("SHA-256").digest(dataToSign)
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(keyPair.private as RSAPrivateKey)
            update(dataToSign)
            sign()
        }

        val authData = ByteArray(authBlockSize)
        System.arraycopy(headerAndAuxHash, 0, authData, 0, HASH_SIZE)
        System.arraycopy(signature, 0, authData, HASH_SIZE, SIGNATURE_SIZE)

        val vbmetaBlob = padToMultiple(headerBytes + authData + auxData, BLOCK_SIZE)

        val vbmetaOffset = roundToMultiple(originalImageSize, BLOCK_SIZE.toLong())
        val minRequiredSize = vbmetaOffset + vbmetaBlob.size + BLOCK_SIZE
        val finalPartitionSize = maxOf(
            roundToMultiple(targetPartitionSize, BLOCK_SIZE.toLong()),
            minRequiredSize
        )

        val footerBytes = encodeFooter(
            originalImageSize = originalImageSize,
            vbmetaOffset = vbmetaOffset,
            vbmetaSize = vbmetaBlob.size.toLong()
        )

        RandomAccessFile(imageFile, "rw").use { raf ->
            raf.setLength(finalPartitionSize)
            raf.seek(vbmetaOffset)
            raf.write(vbmetaBlob)
            raf.seek(finalPartitionSize - FOOTER_SIZE)
            raf.write(footerBytes)
        }
    }

    private fun stripExistingFooterIfPresent(imageFile: File, fileLen: Long): Long {
        if (fileLen < FOOTER_SIZE) return fileLen
        val footerBuf = ByteArray(FOOTER_SIZE)
        RandomAccessFile(imageFile, "rw").use { raf ->
            raf.seek(fileLen - FOOTER_SIZE)
            raf.readFully(footerBuf)
            val bb = ByteBuffer.wrap(footerBuf).order(ByteOrder.BIG_ENDIAN)
            val magic = ByteArray(4)
            bb.get(magic)
            if (String(magic, Charsets.US_ASCII) == FOOTER_MAGIC) {
                bb.int // version_major
                bb.int // version_minor
                val originalSize = bb.long
                if (originalSize in 1 until fileLen) {
                    raf.setLength(originalSize)
                    return originalSize
                }
            }
        }
        return fileLen
    }

    private fun computeSaltedSha256(file: File, length: Long, salt: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        val buf = ByteArray(64 * 1024)
        var remaining = length
        file.inputStream().use { input ->
            while (remaining > 0) {
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val read = input.read(buf, 0, toRead)
                if (read <= 0) break
                md.update(buf, 0, read)
                remaining -= read
            }
        }
        return md.digest()
    }

    private fun encodeHashDescriptor(
        imageSize: Long,
        partitionName: String,
        salt: ByteArray,
        digest: ByteArray
    ): ByteArray {
        val nameBytes = partitionName.toByteArray(Charsets.UTF_8)
        val numBytesFollowing = roundToMultiple(
            HASH_DESCRIPTOR_SIZE - 16 + nameBytes.size + salt.size + digest.size,
            8
        )
        val totalSize = 16 + numBytesFollowing
        val bb = ByteBuffer.allocate(totalSize).order(ByteOrder.BIG_ENDIAN)
        bb.putLong(HASH_DESCRIPTOR_TAG)
        bb.putLong(numBytesFollowing.toLong())
        bb.putLong(imageSize)

        val algoBytes = ByteArray(32)
        val sha256Ascii = "sha256".toByteArray(Charsets.US_ASCII)
        System.arraycopy(sha256Ascii, 0, algoBytes, 0, sha256Ascii.size)
        bb.put(algoBytes)

        bb.putInt(nameBytes.size)
        bb.putInt(salt.size)
        bb.putInt(digest.size)
        bb.putInt(0) // flags
        bb.put(ByteArray(60)) // reserved
        bb.put(nameBytes)
        bb.put(salt)
        bb.put(digest)
        return bb.array()
    }

    /**
     * Encodes RSA-4096 public key in `AvbRSAPublicKeyHeader` format (`num_bits`, `n0inv`, `n`, `rr`).
     */
    fun encodeAvbRsaPublicKey(publicKey: RSAPublicKey): ByteArray {
        val n = publicKey.modulus
        val b = BigInteger.ONE.shiftLeft(32)
        val n0inv = b.subtract(n.mod(b).modInverse(b)).toLong() and 0xFFFFFFFFL
        val r = BigInteger.ONE.shiftLeft(KEY_BITS)
        val rr = r.multiply(r).mod(n)

        val out = ByteArrayOutputStream(8 + 2 * (KEY_BITS / 8))
        val hdr = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
        hdr.putInt(KEY_BITS)
        hdr.putInt(n0inv.toInt())
        out.write(hdr.array())
        out.write(toFixedUnsignedBytes(n, KEY_BITS / 8))
        out.write(toFixedUnsignedBytes(rr, KEY_BITS / 8))
        return out.toByteArray()
    }

    private fun toFixedUnsignedBytes(value: BigInteger, size: Int): ByteArray {
        val raw = value.toByteArray()
        val result = ByteArray(size)
        val srcOffset = if (raw.size > size && raw[0] == 0.toByte()) raw.size - size else 0
        val copyLen = minOf(raw.size - srcOffset, size)
        System.arraycopy(raw, srcOffset, result, size - copyLen, copyLen)
        return result
    }

    private fun encodeVbMetaHeader(
        authBlockSize: Long,
        auxBlockSize: Long,
        publicKeyOffset: Long,
        publicKeySize: Long,
        descriptorsSize: Long
    ): ByteArray {
        val bb = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.BIG_ENDIAN)
        bb.put(AVB_MAGIC.toByteArray(Charsets.US_ASCII))
        bb.putInt(1) // required_libavb_version_major
        bb.putInt(0) // required_libavb_version_minor
        bb.putLong(authBlockSize)
        bb.putLong(auxBlockSize)
        bb.putInt(ALGORITHM_SHA256_RSA4096)
        bb.putLong(0L) // hash_offset
        bb.putLong(HASH_SIZE.toLong())
        bb.putLong(HASH_SIZE.toLong()) // signature_offset
        bb.putLong(SIGNATURE_SIZE.toLong())
        bb.putLong(publicKeyOffset)
        bb.putLong(publicKeySize)
        bb.putLong(0L) // public_key_metadata_offset
        bb.putLong(0L) // public_key_metadata_size
        bb.putLong(0L) // descriptors_offset
        bb.putLong(descriptorsSize)
        bb.putLong(0L) // rollback_index
        bb.putInt(0) // flags
        bb.putInt(0) // rollback_index_location

        val releaseBuf = ByteArray(48)
        val releaseBytes = RELEASE_STRING.toByteArray(Charsets.US_ASCII)
        System.arraycopy(releaseBytes, 0, releaseBuf, 0, minOf(releaseBytes.size, 47))
        bb.put(releaseBuf)
        bb.put(ByteArray(80)) // reserved
        return bb.array()
    }

    private fun encodeFooter(
        originalImageSize: Long,
        vbmetaOffset: Long,
        vbmetaSize: Long
    ): ByteArray {
        val bb = ByteBuffer.allocate(FOOTER_SIZE).order(ByteOrder.BIG_ENDIAN)
        bb.put(FOOTER_MAGIC.toByteArray(Charsets.US_ASCII))
        bb.putInt(1) // version_major
        bb.putInt(0) // version_minor
        bb.putLong(originalImageSize)
        bb.putLong(vbmetaOffset)
        bb.putLong(vbmetaSize)
        bb.put(ByteArray(28)) // reserved
        return bb.array()
    }

    private fun padToMultiple(data: ByteArray, multiple: Int): ByteArray {
        val paddedLen = roundToMultiple(data.size, multiple)
        return if (paddedLen == data.size) data else data.copyOf(paddedLen)
    }

    private fun roundToMultiple(value: Int, multiple: Int): Int {
        val rem = value % multiple
        return if (rem == 0) value else value + (multiple - rem)
    }

    private fun roundToMultiple(value: Long, multiple: Long): Long {
        val rem = value % multiple
        return if (rem == 0L) value else value + (multiple - rem)
    }
}
