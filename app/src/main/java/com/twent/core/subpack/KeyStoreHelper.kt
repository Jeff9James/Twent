package com.twent.core.subpack

import android.content.Context
import com.twent.util.AppLogger
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.File
import java.io.FileInputStream
import java.security.KeyStore
import java.security.Provider
import java.security.Security

class KeyStoreHelper {
    companion object {
        private const val TAG = "KeyStoreHelper"

        private var bcProvider: Provider? = null

        /**
         * registerBouncyCastleprovider
         * @return yesnosuccessregister
         */
        @JvmStatic
        fun registerBouncyCastleProvider(): Boolean {
            try {
                Security.removeProvider("BC")

                val provider = BouncyCastleProvider()

                val position = Security.insertProviderAt(provider, 1)

                // savereference
                bcProvider = provider

                return position > 0
            } catch (e: Exception) {
                AppLogger.e(TAG, "registerBouncyCastleprogramfailed: ${e.message}", e)
                return false
            }
        }

        /**
         */
        @JvmStatic
        fun getKeyStoreInstance(keyStoreType: String): KeyStore? {
            try {
                if (keyStoreType == "PKCS12") {
                    registerBouncyCastleProvider()

                    return KeyStore.getInstance(keyStoreType)
                } else {
                    return KeyStore.getInstance(keyStoreType)
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "get${keyStoreType}keyinstancefailed: ${e.message}", e)
                return null
            }
        }

        /**
         * @return yesnovalid
         */
        @JvmStatic
        fun validateKeystore(file: File, type: String, password: String): Boolean {
            try {
                if (type == "PKCS12") {
                    registerBouncyCastleProvider()
                }

                val keyStore = getKeyStoreInstance(type) ?: return false

                FileInputStream(file).use { input ->
                    keyStore.load(input, password.toCharArray())

                    return keyStore.aliases().hasMoreElements()
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "$type keyverifyfailed: ${e.message}")
                return false
            }
        }

        /**
         * @param context appcontext
         */
        @JvmStatic
        fun loadKeystoreFromAsset(
                context: Context,
                assetName: String,
                outputFileName: String
        ): File? {
            try {
                val keystoreFile = File(context.filesDir, outputFileName)

                if (keystoreFile.exists() && keystoreFile.length() > 1000) {
                    return keystoreFile
                }

                if (keystoreFile.exists()) {
                    keystoreFile.delete()
                }

                context.assets.open(assetName).use { input ->
                    val bytes = input.readBytes()

                    if (bytes.size < 1000) {
                        AppLogger.e(TAG, "keyfilelargesmallexception: ${bytes.size}section")
                        return null
                    }

                    keystoreFile.outputStream().use { output ->
                        output.write(bytes)
                        output.flush()
                    }
                }

                return if (keystoreFile.exists() && keystoreFile.length() > 1000) {
                    keystoreFile
                } else {
                    null
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "built-inkeyfailed: ${e.message}", e)
                return null
            }
        }

        /**
         * @param context appcontext
         */
        @JvmStatic
        fun getOrCreateKeystore(context: Context): File {
            registerBouncyCastleProvider()

            val pkcs12KeyStoreFile = File(context.filesDir, "pkcs12.keystore")
            if (pkcs12KeyStoreFile.exists() && pkcs12KeyStoreFile.length() > 1000) {
                if (validateKeystore(pkcs12KeyStoreFile, "PKCS12", "android")) {
                    return pkcs12KeyStoreFile
                }
            }

            val jksKeyStoreFile = File(context.filesDir, "jks.jks")
            if (jksKeyStoreFile.exists() && jksKeyStoreFile.length() > 1000) {
                if (validateKeystore(jksKeyStoreFile, "JKS", "android")) {
                    return jksKeyStoreFile
                }
            }

            val keystoreFiles = listOf(Pair("pkcs12.keystore", "PKCS12"), Pair("jks.jks", "JKS"))

            for ((assetName, type) in keystoreFiles) {
                try {
                    val keyStoreFile = loadKeystoreFromAsset(context, assetName, assetName)
                    if (keyStoreFile != null && validateKeystore(keyStoreFile, type, "android")) {
                        return keyStoreFile
                    }
                } catch (e: Exception) {
                }
            }

            return pkcs12KeyStoreFile
        }
    }
}
