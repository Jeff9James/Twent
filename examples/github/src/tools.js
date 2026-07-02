"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.toolImpl = void 0;
const wrap_1 = require("./utils/wrap");
const repos_1 = require("./github/repos");
const issues_1 = require("./github/issues");
const pulls_1 = require("./github/pulls");
const contents_1 = require("./github/contents");
const branches_1 = require("./github/branches");
const patch_1 = require("./github/patch");
const fileApply_1 = require("./local/fileApply");
const terminal_1 = require("./local/terminal");
exports.toolImpl = {
    search_repositories: (p) => (0, wrap_1.wrap)(repos_1.searchRepositories, p, 'repositorysuccess', 'repositoryfailed'),
    get_repository: (p) => (0, wrap_1.wrap)(repos_1.getRepository, p, 'getrepositoryinformationsuccess', 'getrepositoryinformationfailed'),
    list_issues: (p) => (0, wrap_1.wrap)(issues_1.listIssues, p, 'get Issues success', 'get Issues failed'),
    create_issue: (p) => (0, wrap_1.wrap)(issues_1.createIssue, p, 'create Issue success', 'create Issue failed'),
    comment_issue: (p) => (0, wrap_1.wrap)(issues_1.commentIssue, p, 'commentsuccess', 'commentfailed'),
    list_issue_comments: (p) => (0, wrap_1.wrap)(issues_1.listIssueComments, p, 'get Issue commentsuccess', 'get Issue commentfailed'),
    list_pull_requests: (p) => (0, wrap_1.wrap)(pulls_1.listPullRequests, p, 'get PR listsuccess', 'get PR listfailed'),
    create_pull_request: (p) => (0, wrap_1.wrap)(pulls_1.createPullRequest, p, 'create PR success', 'create PR failed'),
    get_pull_request: (p) => (0, wrap_1.wrap)(pulls_1.getPullRequest, p, 'get PR success', 'get PR failed'),
    merge_pull_request: (p) => (0, wrap_1.wrap)(pulls_1.mergePullRequest, p, 'merge PR success', 'merge PR failed'),
    get_file_content: (p) => (0, wrap_1.wrap)(contents_1.getFileContent, p, 'filesuccess', 'filefailed'),
    create_or_update_file: (p) => (0, wrap_1.wrap)(contents_1.createOrUpdateFile, p, 'commitfilesuccess', 'commitfilefailed'),
    delete_file: (p) => (0, wrap_1.wrap)(contents_1.deleteFile, p, 'deletefilesuccess', 'deletefilefailed'),
    create_branch: (p) => (0, wrap_1.wrap)(branches_1.createBranch, p, 'createbranchsuccess', 'createbranchfailed'),
    patch_file_in_repo: (p) => (0, wrap_1.wrap)(patch_1.patchFileInRepo, p, 'repositoryfileupdatesuccess', 'repositoryfileupdatefailed'),
    apply_local_replace: (p) => (0, wrap_1.wrap)(fileApply_1.applyLocalReplace, p, 'localupdatesuccess', 'localupdatefailed'),
    apply_local_delete: (p) => (0, wrap_1.wrap)(fileApply_1.applyLocalDelete, p, 'localdeletesegmentsuccess', 'localdeletesegmentfailed'),
    overwrite_local_file: (p) => (0, wrap_1.wrap)(fileApply_1.overwriteLocalFile, p, 'localsuccess', 'localfailed'),
    terminal_exec: (p) => (0, wrap_1.wrap)(terminal_1.terminalExec, p, 'success', 'failed')
};
