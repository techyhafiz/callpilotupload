package com.callpilot.phone.ai.bridge

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.conscrypt.Conscrypt
import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit

/**
 * Self-contained ADB client identity & connection manager backed by persisted 2048-bit RSA keys
 * in `filesDir/adb_keys` so Wireless Debugging pairing only happens once per device.
 */
class PhonexaAdbConnectionManager private constructor(
    context: Context,
) : AbsAdbConnectionManager() {

    private val privateKey: PrivateKey
    private val certificate: Certificate

    init {
        api = Build.VERSION.SDK_INT
        setTimeout(15, TimeUnit.SECONDS)

        val keyDir = File(context.applicationContext.filesDir, "adb_keys").apply { mkdirs() }
        val keyFile = File(keyDir, "phonexa_adb.pk8")
        val certFile = File(keyDir, "phonexa_adb.der")

        val loaded = loadKeys(keyFile, certFile)
        if (loaded != null) {
            privateKey = loaded.first
            certificate = loaded.second
        } else {
            val generated = generateAndPersistKeys(keyFile, certFile)
            privateKey = generated.first
            certificate = generated.second
        }
    }

    override fun getPrivateKey(): PrivateKey = privateKey

    override fun getCertificate(): Certificate = certificate

    override fun getDeviceName(): String = "CallPilot"

    private fun loadKeys(keyFile: File, certFile: File): Pair<PrivateKey, Certificate>? {
        if (!keyFile.isFile || !certFile.isFile) return null
        return runCatching {
            val pkBytes = keyFile.readBytes()
            val kf = KeyFactory.getInstance("RSA")
            val priv = kf.generatePrivate(PKCS8EncodedKeySpec(pkBytes))
            val cert = certFile.readBytes().let { bytes ->
                CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(bytes))
            }
            priv to cert
        }.getOrNull()
    }

    private fun generateAndPersistKeys(keyFile: File, certFile: File): Pair<PrivateKey, Certificate> {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom())
        val pair = kpg.generateKeyPair()
        val pub = pair.public
        val priv = pair.private

        val subject = X500Name("CN=Phonexa")
        val now = Date()
        val expiry = Date(System.currentTimeMillis() + 10L * 365L * 24L * 3600L * 1000L)
        val serial = BigInteger(64, SecureRandom()).abs().let {
            if (it == BigInteger.ZERO) BigInteger.ONE else it
        }
        val certBuilder = JcaX509v3CertificateBuilder(
            subject,
            serial,
            now,
            expiry,
            subject,
            pub,
        )
        val signer = JcaContentSignerBuilder("SHA512withRSA")
            .setProvider(BouncyCastleProvider())
            .build(priv)
        val cert = JcaX509CertificateConverter()
            .setProvider(BouncyCastleProvider())
            .getCertificate(certBuilder.build(signer))

        keyFile.writeBytes(priv.encoded)
        certFile.writeBytes(cert.encoded)
        return priv to cert
    }

    companion object {
        @Volatile
        private var instance: PhonexaAdbConnectionManager? = null

        @Synchronized
        fun getInstance(context: Context): PhonexaAdbConnectionManager {
            runCatching {
                if (Security.getProvider("Conscrypt") == null) {
                    Security.insertProviderAt(Conscrypt.newProvider(), 1)
                }
            }
            return instance ?: PhonexaAdbConnectionManager(context.applicationContext).also {
                instance = it
            }
        }
    }
}
