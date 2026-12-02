package com.example.adbwifiinstaller

import android.content.Context
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit

class MyAdbConnectionManager(context: Context) : AbsAdbConnectionManager() {
    private val privateKeyFile = File(context.filesDir, "adb_private.key")
    private val certFile = File(context.filesDir, "adb_public.cert")

    private var mPrivateKey: PrivateKey? = null
    private var mCertificate: Certificate? = null

    init {
        setTimeout(60, TimeUnit.SECONDS)
        loadOrGenerateKeys()
    }

    private fun loadOrGenerateKeys() {
        if (privateKeyFile.exists() && certFile.exists()) {
            try {
                val keyBytes = privateKeyFile.readBytes()
                val keySpec = PKCS8EncodedKeySpec(keyBytes)
                mPrivateKey = KeyFactory.getInstance("RSA").generatePrivate(keySpec)

                certFile.inputStream().use { input ->
                    mCertificate = CertificateFactory.getInstance("X.509").generateCertificate(input)
                }
                return
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        val keyPairGenerator = KeyPairGenerator.getInstance("RSA")
        keyPairGenerator.initialize(2048)
        val keyPair = keyPairGenerator.generateKeyPair()
        mPrivateKey = keyPair.private

        val subject = X500Name("CN=AdbWifiInstaller")
        val now = System.currentTimeMillis()
        val startDate = Date(now - 24 * 60 * 60 * 1000L)
        val endDate = Date(now + 10 * 365 * 24 * 60 * 60 * 1000L)

        val certBuilder = JcaX509v3CertificateBuilder(
            subject,
            BigInteger.valueOf(now),
            startDate,
            endDate,
            subject,
            keyPair.public
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private)
        mCertificate = JcaX509CertificateConverter().getCertificate(certBuilder.build(signer))

        privateKeyFile.writeBytes(mPrivateKey!!.encoded)
        certFile.writeBytes(mCertificate!!.encoded)
    }

    override fun getPrivateKey(): PrivateKey = mPrivateKey!!

    override fun getCertificate(): Certificate = mCertificate!!

    override fun getDeviceName(): String = "AdbWifiInstaller"
}
