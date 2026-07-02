package com.twent.ui.features.chat.webview.workspace.process

import com.twent.util.AppLogger
import java.io.File

/**
 */
object GitIgnoreFilter {
    private const val TAG = "GitIgnoreFilter"
    
    private val DEFAULT_EXCLUDES = setOf(".backup", ".operit")
    
    /**
     */
    fun loadRules(workspaceDir: File): List<String> {
        val rules = mutableListOf<String>()
        
        rules.addAll(DEFAULT_EXCLUDES)
        
        try {
            val gitignoreFile = File(workspaceDir, ".gitignore")
            if (gitignoreFile.exists() && gitignoreFile.isFile) {
                gitignoreFile.readLines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") } // nulland
                    .forEach { rules.add(it) }
                AppLogger.d(TAG, "already ${rules.size} item from ${gitignoreFile.absolutePath}")
            } else {
                AppLogger.d(TAG, ".gitignore filenotin，onlyusingdefault")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, " .gitignore filefailed", e)
        }
        
        return rules
    }
    
    /**
     */
    fun shouldIgnore(file: File, workspaceDir: File, rules: List<String>): Boolean {
        val relativePath = try {
            file.relativeTo(workspaceDir).path.replace(File.separatorChar, '/')
        } catch (e: Exception) {
            return false
        }
        
        val fileName = file.name
        
        for (rule in rules) {
            if (matchesRule(relativePath, fileName, file.isDirectory, rule)) {
                return true
            }
        }
        
        return false
    }

    fun shouldIgnore(relativePath: String, fileName: String, isDirectory: Boolean, rules: List<String>): Boolean {
        val rel = relativePath.trimStart('/').replace('\\', '/').trimStart('/')
        val name = fileName

        for (rule in rules) {
            if (matchesRule(rel, name, isDirectory, rule)) {
                return true
            }
        }

        return false
    }
    
    /**
     */
    private fun matchesRule(relativePath: String, fileName: String, isDirectory: Boolean, rule: String): Boolean {
        var pattern = rule.trim()
        if (pattern.isEmpty()) return false
        
        if (pattern.startsWith("!")) {
            return false // notsupportno
        }
        
        val dirOnly = pattern.endsWith("/")
        if (dirOnly) {
            if (!isDirectory) return false
            pattern = pattern.removeSuffix("/")
        }
        
        val rootOnly = pattern.startsWith("/")
        if (rootOnly) {
            pattern = pattern.removePrefix("/")
        }
        
        return when {
            rootOnly -> matchPattern(relativePath, pattern)
            
            pattern.contains("/") -> matchPattern(relativePath, pattern) || relativePath.endsWith("/$pattern")
            
            else -> {
                fileName == pattern || 
                matchPattern(fileName, pattern) ||
                relativePath.split("/").any { matchPattern(it, pattern) }
            }
        }
    }
    
    /**
     */
    private fun matchPattern(text: String, pattern: String): Boolean {
        if (pattern.startsWith("**/")) {
            val subPattern = pattern.removePrefix("**/")
            return text.endsWith(subPattern) || matchPattern(text, subPattern)
        }
        
        if (pattern.endsWith("/**")) {
            val prefix = pattern.removeSuffix("/**")
            return text.startsWith(prefix) || text == prefix
        }
        
        if (pattern.contains("*")) {
            return matchWildcard(text, pattern)
        }
        
        return text == pattern
    }
    
    /**
     */
    private fun matchWildcard(text: String, pattern: String): Boolean {
        val regex = pattern
            .replace(".", "\\.")
            .replace("*", ".*")
            .replace("?", ".")
        
        return try {
            text.matches(Regex("^$regex$"))
        } catch (e: Exception) {
            false
        }
    }
}

