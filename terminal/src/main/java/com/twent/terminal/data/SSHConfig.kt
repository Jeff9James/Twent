package com.twent.terminal.data

/**
 */
data class SSHConfig(
    val host: String,
    val port: Int = 22,
    val username: String,
    val authType: SSHAuthType,
    val password: String? = null,
    val privateKeyPath: String? = null,
    val passphrase: String? = null,
    val enableReverseTunnel: Boolean = false,
    val remoteTunnelPort: Int = 8881,
    val localSshPort: Int = 2223,  // localSSHDserviceport
    val localSshPassword: String = "3688368398",
    val localSshUsername: String = "android",
    val enablePortForwarding: Boolean = true,
    val localForwardPort: Int = 8751,  // locallistenport
    val remoteForwardPort: Int = 8752,  // remoteport
    val enableKeepAlive: Boolean = true,  // yesnoenable
    val keepAliveInterval: Int = 30  // sendbetween（）
)

/**
 * SSH authenticatetype
 */
enum class SSHAuthType {
    /**
     * passwordauthenticate
     */
    PASSWORD,
    
    /**
     */
    PUBLIC_KEY
}

/**
 */
enum class SSHConnectionStatus {
    /**
     */
    DISCONNECTED,
    
    /**
     */
    CONNECTING,
    
    /**
     * connected
     */
    CONNECTED,
    
    /**
     */
    FAILED
}

