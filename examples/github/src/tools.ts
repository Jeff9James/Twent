import { wrap } from './utils/wrap';
import { searchRepositories, getRepository } from './github/repos';
import { listIssues, createIssue, commentIssue, listIssueComments } from './github/issues';
import { listPullRequests, createPullRequest, getPullRequest, mergePullRequest } from './github/pulls';
import { getFileContent, createOrUpdateFile, deleteFile } from './github/contents';
import { createBranch } from './github/branches';
import { patchFileInRepo } from './github/patch';
import { applyLocalReplace, applyLocalDelete, overwriteLocalFile } from './local/fileApply';
import { terminalExec } from './local/terminal';

export const toolImpl = {
    search_repositories: (p: any) => wrap(searchRepositories, p, 'repositorysuccess', 'repositoryfailed'),
    get_repository: (p: any) => wrap(getRepository, p, 'getrepositoryinformationsuccess', 'getrepositoryinformationfailed'),

    list_issues: (p: any) => wrap(listIssues, p, 'get Issues success', 'get Issues failed'),
    create_issue: (p: any) => wrap(createIssue, p, 'create Issue success', 'create Issue failed'),
    comment_issue: (p: any) => wrap(commentIssue, p, 'commentsuccess', 'commentfailed'),
    list_issue_comments: (p: any) => wrap(listIssueComments, p, 'get Issue commentsuccess', 'get Issue commentfailed'),

    list_pull_requests: (p: any) => wrap(listPullRequests, p, 'get PR listsuccess', 'get PR listfailed'),
    create_pull_request: (p: any) => wrap(createPullRequest, p, 'create PR success', 'create PR failed'),
    get_pull_request: (p: any) => wrap(getPullRequest, p, 'get PR success', 'get PR failed'),
    merge_pull_request: (p: any) => wrap(mergePullRequest, p, 'merge PR success', 'merge PR failed'),

    get_file_content: (p: any) => wrap(getFileContent, p, 'filesuccess', 'filefailed'),
    create_or_update_file: (p: any) => wrap(createOrUpdateFile, p, 'commitfilesuccess', 'commitfilefailed'),
    delete_file: (p: any) => wrap(deleteFile, p, 'deletefilesuccess', 'deletefilefailed'),
    create_branch: (p: any) => wrap(createBranch, p, 'createbranchsuccess', 'createbranchfailed'),
    patch_file_in_repo: (p: any) => wrap(patchFileInRepo, p, 'repositoryfileupdatesuccess', 'repositoryfileupdatefailed'),

    apply_local_replace: (p: any) => wrap(applyLocalReplace as any, p, 'localupdatesuccess', 'localupdatefailed'),
    apply_local_delete: (p: any) => wrap(applyLocalDelete as any, p, 'localdeletesegmentsuccess', 'localdeletesegmentfailed'),
    overwrite_local_file: (p: any) => wrap(overwriteLocalFile as any, p, 'localsuccess', 'localfailed'),

    terminal_exec: (p: any) => wrap(terminalExec as any, p, 'success', 'failed')
};
