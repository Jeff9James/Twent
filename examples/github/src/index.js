"use strict";
/* METADATA
{
  "name": "github",
  "description": { "zh": "based on GitHub REST API toolset（notdependent GitHub MCP）。including GitHub （repository/Issues/PR/filecommit/branch/commit）andlocal（apply_file update、terminal ）capability。", "en": "A toolkit built on the GitHub REST API (does not depend on GitHub MCP). Includes GitHub-side operations (repos/issues/PRs/commits/branches/diffs) and local-side utilities (apply_file patch updates, terminal)." },
  "env": [
    {
      "name": "GITHUB_TOKEN",
      "description": { "zh": "GitHub API authenticatetoken", "en": "GitHub API authentication token" },
      "required": true
    },
    {
      "name": "GITHUB_API_BASE_URL",
      "description": { "zh": "GitHub API  URL", "en": "GitHub API base URL" },
      "required": false,
      "defaultValue": "https://api.github.com"
    }
  ],
  "enabledByDefault": false,
  "tools": [
    {
      "name": "search_repositories",
      "description": { "zh": " GitHub repository（/search/repositories）。", "en": "Search GitHub repositories (/search/repositories)." },
      "parameters": [
        { "name": "query", "description": { "zh": "offkey（GitHub search query）", "en": "Search keywords (GitHub search query)." }, "type": "string", "required": true },
        { "name": "sort", "description": { "zh": "field：stars/forks/help-wanted-issues/updated", "en": "Sort field: stars/forks/help-wanted-issues/updated." }, "type": "string", "required": false },
        { "name": "order", "description": { "zh": "：desc/asc", "en": "Sort order: desc/asc." }, "type": "string", "required": false },
        { "name": "page", "description": { "zh": "（default 1）", "en": "Page number (default: 1)." }, "type": "number", "required": false },
        { "name": "per_page", "description": { "zh": "each（default 30，mostlarge 100）", "en": "Items per page (default: 30, max: 100)." }, "type": "number", "required": false }
      ]
    },
    {
      "name": "get_repository",
      "description": { "zh": "getrepositoryinformation（/repos/{owner}/{repo}）。", "en": "Get repository information (/repos/{owner}/{repo})." },
      "parameters": [
        { "name": "owner", "description": { "zh": "repository owner", "en": "Repository owner." }, "type": "string", "required": true },
        { "name": "repo", "description": { "zh": "repository name", "en": "Repository name." }, "type": "string", "required": true }
      ]
    },
    {
      "name": "list_issues",
      "description": { "zh": "outrepository Issues（/repos/{owner}/{repo}/issues）。note：GitHub  issues API defaultalsowillincluding PR，needwantwhenavailable include_pull_requests 。", "en": "List repository issues (/repos/{owner}/{repo}/issues). Note: GitHub issues API also includes PRs by default; use include_pull_requests when needed." },
      "parameters": [
        { "name": "owner", "description": { "zh": "repository owner", "en": "Repository owner." }, "type": "string", "required": true },
        { "name": "repo", "description": { "zh": "repository name", "en": "Repository name." }, "type": "string", "required": true },
        { "name": "state", "description": { "zh": "open/closed/all（default open）", "en": "open/closed/all (default: open)." }, "type": "string", "required": false },
        { "name": "labels", "description": { "zh": "labels ", "en": "Labels, comma-separated." }, "type": "string", "required": false },
        { "name": "creator", "description": { "zh": "create login", "en": "Creator login." }, "type": "string", "required": false },
        { "name": "page", "description": { "zh": "（default 1）", "en": "Page number (default: 1)." }, "type": "number", "required": false },
        { "name": "per_page", "description": { "zh": "each（default 30，mostlarge 100）", "en": "Items per page (default: 30, max: 100)." }, "type": "number", "required": false },
        { "name": "include_pull_requests", "description": { "zh": "yesno PR（default false，onlyback issue）", "en": "Whether to include PRs (default: false; issues only)." }, "type": "boolean", "required": false }
      ]
    },
    {
      "name": "create_issue",
      "description": { "zh": "create Issue（/repos/{owner}/{repo}/issues）。", "en": "Create an issue (/repos/{owner}/{repo}/issues)." },
      "parameters": [
        { "name": "owner", "description": { "zh": "repository owner", "en": "Repository owner." }, "type": "string", "required": true },
        { "name": "repo", "description": { "zh": "repository name", "en": "Repository name." }, "type": "string", "required": true },
        { "name": "title", "description": { "zh": "Issue title", "en": "Issue title." }, "type": "string", "required": true },
        { "name": "body", "description": { "zh": "Issue content", "en": "Issue body." }, "type": "string", "required": false },
        { "name": "labels", "description": { "zh": "labels array（stringarray）", "en": "Labels array (string array)." }, "type": "array", "required": false },
        { "name": "assignees", "description": { "zh": "assignees array（stringarray）", "en": "Assignees array (string array)." }, "type": "array", "required": false }
      ]
    },
    {
      "name": "comment_issue",
      "description": { "zh": " Issue/PR comment（/repos/{owner}/{repo}/issues/{issue_number}/comments）。", "en": "Comment on an issue/PR (/repos/{owner}/{repo}/issues/{issue_number}/comments)." },
      "parameters": [
        { "name": "owner", "description": { "zh": "repository owner", "en": "Repository owner." }, "type": "string", "required": true },
        { "name": "repo", "description": { "zh": "repository name", "en": "Repository name." }, "type": "string", "required": true },
        { "name": "issue_number", "description": { "zh": "Issue ", "en": "Issue number." }, "type": "number", "required": true },
        { "name": "body", "description": { "zh": "commentcontent", "en": "Comment body." }, "type": "string", "required": true }
      ]
    },
    {
      "name": "list_issue_comments",
      "description": { "zh": "out Issue/PR comment（/repos/{owner}/{repo}/issues/{issue_number}/comments）。", "en": "List comments on an issue/PR (/repos/{owner}/{repo}/issues/{issue_number}/comments)." },
      "parameters": [
        { "name": "owner", "description": { "zh": "repository owner", "en": "Repository owner." }, "type": "string", "required": true },
        { "name": "repo", "description": { "zh": "repository name", "en": "Repository name." }, "type": "string", "required": true },
        { "name": "issue_number", "description": { "zh": "Issue ", "en": "Issue number." }, "type": "number", "required": true },
        { "name": "page", "description": { "zh": "（default 1）", "en": "Page number (default: 1)." }, "type": "number", "required": false },
        { "name": "per_page", "description": { "zh": "each（default 30，mostlarge 100）", "en": "Items per page (default: 30, max: 100)." }, "type": "number", "required": false }
      ]
    },
    {
      "name": "list_pull_requests",
      "description": { "zh": "out PR（/repos/{owner}/{repo}/pulls）。", "en": "List pull requests (/repos/{owner}/{repo}/pulls)." },
      "parameters": [
        { "name": "owner", "description": { "zh": "repository owner", "en": "Repository owner." }, "type": "string", "required": true },
        { "name": "repo", "description": { "zh": "repository name", "en": "Repository name." }, "type": "string", "required": true },
        { "name": "state", "description": { "zh": "open/closed/all（default open）", "en": "open/closed/all (default: open)." }, "type": "string", "required": false },
        { "name": "head", "description": { "zh": "head through（optional）", "en": "Head filter (optional)." }, "type": "string", "required": false },
        { "name": "base", "description": { "zh": "base through（optional）", "en": "Base filter (optional)." }, "type": "string", "required": false },
        { "name": "page", "description": { "zh": "（default 1）", "en": "Page number (default: 1)." }, "type": "number", "required": false },
        { "name": "per_page", "description": { "zh": "each（default 30，mostlarge 100）", "en": "Items per page (default: 30, max: 100)." }, "type": "number", "required": false }
      ]
    },
    {
      "name": "create_pull_request",
      "description": { "zh": "create PR（/repos/{owner}/{repo}/pulls）。", "en": "Create a pull request (/repos/{owner}/{repo}/pulls)." },
      "parameters": [
        { "name": "owner", "description": { "zh": "repository owner", "en": "Repository owner." }, "type": "string", "required": true },
        { "name": "repo", "description": { "zh": "repository name", "en": "Repository name." }, "type": "string", "required": true },
        { "name": "title", "description": { "zh": "PR title", "en": "PR title." }, "type": "string", "required": true },
        { "name": "head", "description": { "zh": "branch，e.g. feature-branch or owner:branch", "en": "Head branch, e.g. feature-branch or owner:branch." }, "type": "string", "required": true },
        { "name": "base", "description": { "zh": "branch，e.g. main", "en": "Base branch, e.g. main." }, "type": "string", "required": true },
        { "name": "body", "description": { "zh": "PR content", "en": "PR body." }, "type": "string", "required": false },
        { "name": "draft", "description": { "zh": "yesnofor Draft", "en": "Whether this is a draft PR." }, "type": "boolean", "required": false }
      ]
    },
    {
      "name": "get_pull_request",
      "description": { "zh": "get PR （/repos/{owner}/{repo}/pulls/{pull_number}）。", "en": "Get pull request details (/repos/{owner}/{repo}/pulls/{pull_number})." },
      "parameters": [
        { "name": "owner", "description": { "zh": "repository owner", "en": "Repository owner." }, "type": "string", "required": true },
        { "name": "repo", "description": { "zh": "repository name", "en": "Repository name." }, "type": "string", "required": true },
        { "name": "pull_number", "description": { "zh": "PR ", "en": "PR number." }, "type": "number", "required": true }
      ]
    },
    {
      "name": "merge_pull_request",
      "description": { "zh": "merge PR（/repos/{owner}/{repo}/pulls/{pull_number}/merge）。", "en": "Merge a pull request (/repos/{owner}/{repo}/pulls/{pull_number}/merge)." },
      "parameters": [
        { "name": "owner", "description": { "zh": "repository owner", "en": "Repository owner." }, "type": "string", "required": true },
        { "name": "repo", "description": { "zh": "repository name", "en": "Repository name." }, "type": "string", "required": true },
        { "name": "pull_number", "description": { "zh": "PR ", "en": "PR number." }, "type": "number", "required": true },
        { "name": "commit_title", "description": { "zh": "optional，merge commit title", "en": "Optional: merge commit title." }, "type": "string", "required": false },
        { "name": "commit_message", "description": { "zh": "optional，merge commit content", "en": "Optional: merge commit message." }, "type": "string", "required": false },
        { "name": "merge_method", "description": { "zh": "merge/squash/rebase", "en": "merge/squash/rebase." }, "type": "string", "required": false }
      ]
    },
    {
      "name": "get_file_content",
      "description": { "zh": "repositoryfilecontent（/repos/{owner}/{repo}/contents/{path}）。fileyes base64 back，willautodecodefortextback。", "en": "Read repository file content (/repos/{owner}/{repo}/contents/{path}). If the API returns base64, it will be decoded and returned as text." },
      "parameters": [
        { "name": "owner", "description": { "zh": "repository owner", "en": "Repository owner." }, "type": "string", "required": true },
        { "name": "repo", "description": { "zh": "repository name", "en": "Repository name." }, "type": "string", "required": true },
        { "name": "path", "description": { "zh": "file path（e.g. README.md）", "en": "File path (e.g. README.md)." }, "type": "string", "required": true },
        { "name": "ref", "description": { "zh": "branch/Tag/SHA（optional）", "en": "Branch/Tag/SHA (optional)." }, "type": "string", "required": false }
      ]
    },
    {
      "name": "create_or_update_file",
      "description": { "zh": "createorupdaterepositoryfilecommit（/repos/{owner}/{repo}/contents/{path}，PUT）。", "en": "Create or update a repository file and commit it (/repos/{owner}/{repo}/contents/{path}, PUT)." },
      "parameters": [
        { "name": "owner", "description": { "zh": "repository owner", "en": "Repository owner." }, "type": "string", "required": true },
        { "name": "repo", "description": { "zh": "repository name", "en": "Repository name." }, "type": "string", "required": true },
        { "name": "path", "description": { "zh": "file path", "en": "File path." }, "type": "string", "required": true },
        { "name": "message", "description": { "zh": "commitinformation", "en": "Commit message." }, "type": "string", "required": true },
        { "name": "content", "description": { "zh": "filecontent（defaultper utf-8 textencodefor base64）", "en": "File content (base64-encoded as utf-8 text by default)." }, "type": "string", "required": true },
        { "name": "content_encoding", "description": { "zh": "utf-8/base64（default utf-8）", "en": "utf-8/base64 (default: utf-8)." }, "type": "string", "required": false },
        { "name": "branch", "description": { "zh": "branch（optional）", "en": "Target branch (optional)." }, "type": "string", "required": false },
        { "name": "sha", "description": { "zh": "optional：alreadyknow sha（updatefilewhen）", "en": "Optional: known sha (when updating a file)." }, "type": "string", "required": false }
      ]
    },
    {
      "name": "patch_file_in_repo",
      "description": { "zh": "pairrepositoryfileupdate（ [START-REPLACE]/[START-DELETE] block），commit。", "en": "Patch a repository file by applying diff blocks ([START-REPLACE]/[START-DELETE]) and commit." },
      "parameters": [
        { "name": "owner", "description": { "zh": "repository owner", "en": "Repository owner." }, "type": "string", "required": true },
        { "name": "repo", "description": { "zh": "repository name", "en": "Repository name." }, "type": "string", "required": true },
        { "name": "path", "description": { "zh": "file path", "en": "File path." }, "type": "string", "required": true },
        { "name": "message", "description": { "zh": "commitinformation", "en": "Commit message." }, "type": "string", "required": true },
        { "name": "patch", "description": { "zh": "blockstring（canmanyblock）", "en": "Diff blocks string (can include multiple blocks)." }, "type": "string", "required": true },
        { "name": "branch", "description": { "zh": "branch（optional）", "en": "Target branch (optional)." }, "type": "string", "required": false }
      ]
    },
    {
      "name": "delete_file",
      "description": { "zh": "deleterepositoryfilecommit（/repos/{owner}/{repo}/contents/{path}，DELETE）。", "en": "Delete a repository file and commit (/repos/{owner}/{repo}/contents/{path}, DELETE)." },
      "parameters": [
        { "name": "owner", "description": { "zh": "repository owner", "en": "Repository owner." }, "type": "string", "required": true },
        { "name": "repo", "description": { "zh": "repository name", "en": "Repository name." }, "type": "string", "required": true },
        { "name": "path", "description": { "zh": "file path", "en": "File path." }, "type": "string", "required": true },
        { "name": "message", "description": { "zh": "commitinformation", "en": "Commit message." }, "type": "string", "required": true },
        { "name": "branch", "description": { "zh": "branch（optional）", "en": "Target branch (optional)." }, "type": "string", "required": false },
        { "name": "sha", "description": { "zh": "optional：alreadyknow sha（deletefilewhen）", "en": "Optional: known sha (when deleting a file)." }, "type": "string", "required": false }
      ]
    },
    {
      "name": "create_branch",
      "description": { "zh": "based onalreadybranchcreatenewbranch（/git/refs）。", "en": "Create a new branch from an existing branch (/git/refs)." },
      "parameters": [
        { "name": "owner", "description": { "zh": "repository owner", "en": "Repository owner." }, "type": "string", "required": true },
        { "name": "repo", "description": { "zh": "repository name", "en": "Repository name." }, "type": "string", "required": true },
        { "name": "new_branch", "description": { "zh": "newbranch", "en": "New branch name." }, "type": "string", "required": true },
        { "name": "from_branch", "description": { "zh": "branch（optional，defaultusing default_branch）", "en": "Source branch (optional; defaults to default_branch)." }, "type": "string", "required": false }
      ]
    },
    {
      "name": "apply_local_replace",
      "description": { "zh": "using Tools.Files.apply pairlocalfile REPLACE（endblock）。", "en": "Run Tools.Files.apply REPLACE on a local file (structured blocks)." },
      "parameters": [
        { "name": "path", "description": { "zh": "localfile path", "en": "Local file path." }, "type": "string", "required": true },
        { "name": "old", "description": { "zh": "wantoldcontentsegment", "en": "Old content snippet to replace." }, "type": "string", "required": true },
        { "name": "new", "description": { "zh": "backnewcontentsegment", "en": "New content snippet." }, "type": "string", "required": true },
        { "name": "environment", "description": { "zh": "android/linux（optional）", "en": "android/linux (optional)." }, "type": "string", "required": false }
      ]
    },
    {
      "name": "apply_local_delete",
      "description": { "zh": "using Tools.Files.apply pairlocalfile DELETE（endblock）。", "en": "Run Tools.Files.apply DELETE on a local file (structured blocks)." },
      "parameters": [
        { "name": "path", "description": { "zh": "localfile path", "en": "Local file path." }, "type": "string", "required": true },
        { "name": "old", "description": { "zh": "wantdeleteoldcontentsegment", "en": "Old content snippet to delete." }, "type": "string", "required": true },
        { "name": "environment", "description": { "zh": "android/linux（optional）", "en": "android/linux (optional)." }, "type": "string", "required": false }
      ]
    },
    {
      "name": "overwrite_local_file",
      "description": { "zh": "localfile（ifinwilldeleteagain）。", "en": "Overwrite a local file (if it exists, it will be deleted before writing)." },
      "parameters": [
        { "name": "path", "description": { "zh": "localfile path", "en": "Local file path." }, "type": "string", "required": true },
        { "name": "content", "description": { "zh": "completefilecontent", "en": "Full file content." }, "type": "string", "required": true },
        { "name": "environment", "description": { "zh": "android/linux（optional）", "en": "android/linux (optional)." }, "type": "string", "required": false }
      ]
    },
    {
      "name": "terminal_exec",
      "description": { "zh": "insessionmediumcommand（Tools.System.terminal）。", "en": "Execute a command in a terminal session (Tools.System.terminal)." },
      "parameters": [
        { "name": "command", "description": { "zh": "wantcommand", "en": "Command to execute." }, "type": "string", "required": true },
        { "name": "session_name", "description": { "zh": "session（optional，default github_tools_session）", "en": "Session name (optional; default: github_tools_session)." }, "type": "string", "required": false },
        { "name": "close", "description": { "zh": "yesnobackoffsession", "en": "Whether to close the session after execution." }, "type": "boolean", "required": false }
      ]
    }
  ]
}
*/
Object.defineProperty(exports, "__esModule", { value: true });
/// <reference path="../../types/index.d.ts" />
const tools_1 = require("./tools");
const repos_1 = require("./github/repos");
const api_1 = require("./github/api");
exports.search_repositories = tools_1.toolImpl.search_repositories;
exports.get_repository = tools_1.toolImpl.get_repository;
exports.list_issues = tools_1.toolImpl.list_issues;
exports.create_issue = tools_1.toolImpl.create_issue;
exports.comment_issue = tools_1.toolImpl.comment_issue;
exports.list_issue_comments = tools_1.toolImpl.list_issue_comments;
exports.list_pull_requests = tools_1.toolImpl.list_pull_requests;
exports.create_pull_request = tools_1.toolImpl.create_pull_request;
exports.get_pull_request = tools_1.toolImpl.get_pull_request;
exports.merge_pull_request = tools_1.toolImpl.merge_pull_request;
exports.get_file_content = tools_1.toolImpl.get_file_content;
exports.create_or_update_file = tools_1.toolImpl.create_or_update_file;
exports.patch_file_in_repo = tools_1.toolImpl.patch_file_in_repo;
exports.delete_file = tools_1.toolImpl.delete_file;
exports.create_branch = tools_1.toolImpl.create_branch;
exports.apply_local_replace = tools_1.toolImpl.apply_local_replace;
exports.apply_local_delete = tools_1.toolImpl.apply_local_delete;
exports.overwrite_local_file = tools_1.toolImpl.overwrite_local_file;
exports.terminal_exec = tools_1.toolImpl.terminal_exec;
async function main(params) {
    try {
        const owner = String((params === null || params === void 0 ? void 0 : params.owner) || 'octocat');
        const repo = String((params === null || params === void 0 ? void 0 : params.repo) || 'Hello-World');
        const query = String((params === null || params === void 0 ? void 0 : params.query) || 'operit');
        const baseUrl = (0, api_1.getBaseUrl)();
        const token = (0, api_1.getToken)();
        const repoInfo = await (0, repos_1.getRepository)({ owner, repo });
        const searchResult = await (0, repos_1.searchRepositories)({ query, per_page: 5 });
        complete({
            success: true,
            message: 'GitHub tools main test finished.',
            data: {
                baseUrl,
                hasToken: Boolean(token),
                get_repository: repoInfo,
                search_repositories: searchResult
            }
        });
    }
    catch (error) {
        complete({
            success: false,
            message: `GitHub tools main test failed: ${String(error && error.message ? error.message : error)}`,
            error_stack: String(error && error.stack ? error.stack : '')
        });
    }
}
exports.main = main;
