package com.twent.data.mcp.plugins

import org.json.JSONObject

enum class ProjectType {
    PYTHON,
    NODEJS,
    TYPESCRIPT,
    UNKNOWN
}

data class ProjectStructure(
        val type: ProjectType,
        val hasRequirementsTxt: Boolean = false,
        val hasPyprojectToml: Boolean = false,
        val hasSetupPy: Boolean = false,
        val hasPackageJson: Boolean = false,
        val hasTsConfig: Boolean = false,
        val mainPythonModule: String? = null,
        val mainJsFile: String? = null,
        val mainTsFile: String? = null,
        val hasTsFiles: Boolean = false,
        val configExample: String? = null,
        val moduleNameFromConfig: String? = null,
        val hasTypeScriptDependency: Boolean = false,
        val packageJsonScripts: JSONObject? = null,
        val packageJsonContent: String? = null,
        val tsConfigOutDir: String? = null,
        val tsConfigRootDir: String? = null,
        val tsConfigContent: String? = null,
        val pythonPackageName: String? = null  // from pyproject.toml parse
)
