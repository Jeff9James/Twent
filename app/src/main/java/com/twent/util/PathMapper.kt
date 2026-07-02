package com.twent.util

import android.content.Context
import java.io.File

/**
 * pathmaptoolclass
 */
object PathMapper {
    
    /**
     * 
     * @param context Androidcontext
     */
    fun mapLinuxPath(context: Context, linuxPath: String): String {
        val ubuntuRoot = File(
            context.filesDir,
            "usr/var/lib/proot-distro/installed-rootfs/ubuntu"
        )
        
        val relativePath = linuxPath.trimStart('/')
        
        if (relativePath.isEmpty()) {
            return ubuntuRoot.absolutePath
        }
        
        return File(ubuntuRoot, relativePath).absolutePath
    }
    
    /**
     * 
     * @param environment environmentparametersvalue
     * @return ifyesLinuxenvironmentbacktrue，elsebackfalse
     */
    fun isLinuxEnvironment(environment: String?): Boolean {
        return environment?.lowercase() == "linux"
    }
    
    /**
     * according toenvironmentparametersconvertpath
     * 
     * @param context Androidcontext
     * @param path originalpath
     * @param environment environmentparameters（"android" or "linux"）
     */
    fun resolvePath(context: Context, path: String, environment: String?): String {
        return if (isLinuxEnvironment(environment)) {
            mapLinuxPath(context, path)
        } else {
            path
        }
    }
}

