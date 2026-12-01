package com.adb.wifiinstaller.adb

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date

class MyAdbConnectionManager(context: Context) : AbsAdbConnectionManager() {

    private val privateKeyFile = File(context.filesDir, "adb_private.key")
    private val certFile = File(context.filesDir, "adb_cert.pem")

    private var privateKey: PrivateKey
    private var certificate: Certificate

    init {
        api = Build.VERSION.SDK_INT
        if (privateKeyFile.exists() && certFile.exists()) {
            privateKey = loadPrivateKey()
            certificate = loadCertificate()
        } else {
            val generated = generateAndSaveKeyPair()
            privateKey = generated.first
            certificate = generated.second
        }
    }

    override fun getPrivateKey(): PrivateKey = privateKey

    override fun getCertificate(): Certificate = certificate

    override fun getDeviceName(): String = "AdbWifiInstaller"

    private fun generateAndSaveKeyPair(): Pair<PrivateKey, Certificate> {
        val keyPairGenerator = KeyPairGenerator.getInstance("RSA")
        keyPairGenerator.initialize(2048, SecureRandom())
        val keyPair = keyPairGenerator.generateKeyPair()

        val subject = X500Name("CN=AdbWifiInstaller")
        val serial = BigInteger.valueOf(System.currentTimeMillis())
        val notBefore = Date(System.currentTimeMillis() - 86400000L)
        val notAfter = Date(System.currentTimeMillis() + 3650L * 86400000L)

        val certBuilder = JcaX509v3CertificateBuilder(
            subject, serial, notBefore, notAfter, subject, keyPair.public
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private)
        val certHolder = certBuilder.build(signer)
        val cert = JcaX509CertificateConverter().getCertificate(certHolder)

        FileOutputStream(privateKeyFile).use { it.write(keyPair.private.encoded) }
        FileOutputStream(certFile).use { it.write(cert.encoded) }

        return Pair(keyPair.private, cert)
    }

    private fun loadPrivateKey(): PrivateKey {
        val bytes = privateKeyFile.readBytes()
        val keySpec = PKCS8EncodedKeySpec(bytes)
        return KeyFactory.getInstance("RSA").generatePrivate(keySpec)
    }

    private fun loadCertificate(): Certificate {
        return FileInputStream(certFile).use {
            CertificateFactory.getInstance("X.509").generateCertificate(it)
        }
    }
}
