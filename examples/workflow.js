/* METADATA
{
  name: "workflow"
  description: {
    zh: '''streamtool：create//update/delete/trigger；support on_success/on_error branch；supporttrigger（speech）。'''
    en: '''Workflow management tools for creating/querying/updating/deleting workflows, triggering execution, and branching via on_success/on_error. Supports speech trigger (speech).'''
  }

  enabledByDefault: true

  tools: [
    {
      name: "usage_advice"
      description: {
        zh: '''
streamtoolusingsuggested（ AI）：

- （pair）：
  - nodetype：trigger/execute/condition/logic/extract
  - triggernodetype：manual/schedule/tasker/intent/speech
  - parametersreference（ParameterValue）：staticvalue vs referenceothernodeoutput
  - branch condition ：on_success/on_error/true/false/regex

- important：create_workflow/update_workflow  nodes/connections parametersleveltypeyes string（JSON arraystring）。
  - youobjectarray，levelwillauto JSON.stringify。

- recommendedstream：
  1)  get_all_workflows to workflow_id。
  2) again get_workflow get nodes/connections allend。
-  3) ifyouwant“” nodes/connections：completenewarrayback update_workflow next。
-  4) ifyouonly“” nodes/connections：using patch_workflow（node_patches/connection_patches）。

- nodeand ID：
  - node id can（servicewilldone），ifyouwantcreate connections，suggestedyouin nodes inside id。
  - connections inside source/target canwith：
    - sourceNodeId/targetNodeId（recommended）
    - or source/target/from/to
    - or sourceIndex/targetIndex（per nodes arraydown）
    - or sourceNodeName/targetNodeName（not recommended：will）

- branch condition（）：
  - universaloffkey（used fornodetype）：
    - condition = "on_success" | "success" | "ok"：nodesuccesswhentrigger
    - condition = "on_error" | "error" | "failed"：nodefailedwhentrigger（failedbranch/）
  - pair ConditionNode / LogicNode：
    - condition fornull：default true branch（whenat "true"）
    - condition = "false"：false branch
    - condition = itsitstring：when Regex nodeoutputstring
  - pair Condition/Logic node：
    - condition fornull：etc.at on_success（“nodesuccessjust”）
    - condition = on_error：“nodefailedjust”（failedbranch）

- parametersreference（ParameterValue）：
  - staticvalue：string//valuei.e.can（willbywhen StaticValue）
  - referencenodeoutput：object { nodeId: "<node-id>" }
    - field：nodeId / ref / refNodeId

- triggernodetype（TriggerNode.triggerType）：
  - manual：manualtrigger（UI “triggerstream”）
  - schedule：scheduledtrigger（by WorkManager ）
  - tasker：Tasker eventtrigger
  - intent：system Intent trigger
  - speech：identifyeventtrigger（whenidentifytextmediumcorrectwhentrigger；canmanystreamsimultaneouslytrigger）

  triggerconfiguration TriggerNode.triggerConfig（note：valueallyes string）：
  - schedule：
    - schedule_type: interval | specific_time | cron
    - interval_ms: "900000"  (15)
    - specific_time: "2026-01-04 10:30"  (formatactuallynow)
    - cron_expression: "15 * * * *"  (simple cron)
    - repeat: "true"/"false"
    - enabled: "true"/"false"
  - tasker：
    - command: "start_meeting"  (when Tasker params mediumincludingthisstringtrigger)
  - intent：
    - action: "com.example.MY_ACTION"  (whentothis action  Intent trigger)
  - speech：
    - pattern: ".*(open|start).*(chat|chat|floating window).*"  (correct；identifytext)
    - ignore_case: "true"/"false"  (optional，default true)
    - require_final: "true"/"false"  (optional，default true；true only final resulttrigger)
    - cooldown_ms: "3000"  (optional，default 3000；eachnodetriggercold)
'''
        en: '''
Workflow tool usage advice (for the AI):

- Core concepts (align your reasoning with these semantics):
  - Node types: trigger/execute/condition/logic/extract
  - Trigger node types: manual/schedule/tasker/intent/speech
  - Parameter references (ParameterValue): static values vs references to another node output
  - Connection "condition" meaning: on_success/on_error/true/false/regex

- Important: in create_workflow/update_workflow, nodes/connections are strings (JSON array strings) at the API layer.
  - This example wrapper lets you pass object arrays directly; it will JSON.stringify automatically.

- Recommended flow:
  1) Call get_all_workflows to find the candidate workflow_id.
  2) Call get_workflow to retrieve the full nodes/connections structure.
-  3) If you want to replace nodes/connections entirely: build the full new arrays and use update_workflow once to overwrite.
-  4) If you only want incremental changes: prefer patch_workflow (node_patches/connection_patches).

- Node and connection IDs:
  - Node id can be omitted (server will generate it), but if you need to create connections, strongly recommend explicitly setting node ids in nodes.
  - In connections, source/target can be provided as:
    - sourceNodeId/targetNodeId (recommended)
    - or source/target/from/to
    - or sourceIndex/targetIndex (index within nodes array)
    - or sourceNodeName/targetNodeName (not recommended: duplicates are ambiguous)

- Connection condition (core):
  - Global keywords (works for any node type):
    - condition = "on_success" | "success" | "ok": trigger when the source node succeeds
    - condition = "on_error" | "error" | "failed": trigger when the source node fails (error branch / recovery)
  - For ConditionNode / LogicNode:
    - empty condition: defaults to true branch (equivalent to "true")
    - condition = "false": false branch
    - other string: treated as a Regex to match the source node output string
  - For non-Condition/Logic nodes:
    - empty condition: equivalent to on_success (proceed if the source node succeeded)
    - condition = on_error: proceed if the source node failed (error branch)

- Parameter references (ParameterValue):
  - Static value: write a string/number/boolean directly (treated as StaticValue)
  - Reference another node output: write an object { nodeId: "<node-id>" }
    - compatible fields: nodeId / ref / refNodeId

- Trigger node types (TriggerNode.triggerType):
  - manual: manual trigger (tap "trigger workflow" in UI)
  - schedule: scheduled trigger (WorkManager)
  - tasker: triggered by Tasker events
  - intent: triggered by Android broadcast intents
  - speech: triggered by speech recognition events (fires when recognized text matches a regex; multiple workflows can match)

  Trigger configuration TriggerNode.triggerConfig (note: all values are strings):
  - schedule:
    - schedule_type: interval | specific_time | cron
    - interval_ms: "900000" (15 minutes)
    - specific_time: "2026-01-04 10:30" (format depends on implementation)
    - cron_expression: "15 * * * *" (simplified cron)
    - repeat: "true"/"false"
    - enabled: "true"/"false"
  - tasker:
    - command: "start_meeting" (triggered when Tasker params contains this string)
  - intent:
    - action: "com.example.MY_ACTION" (triggered when receiving this action)
  - speech:
    - pattern: ".*(open|start).*(chat|floating).*" (regex; matches recognized text)
    - ignore_case: "true"/"false" (optional, default true)
    - require_final: "true"/"false" (optional, default true; if true, only final results trigger)
    - cooldown_ms: "3000" (optional, default 3000; per-node cooldown)
'''
      }
      parameters: []
    }

    {
      name: "get_all_workflows"
      description: { zh: "getstreamlist（onlywantinformation：ID/name/enable/etc.）。", en: "List all workflows (summary only: id/name/enabled/stats, etc.)." }
      parameters: []
    }

    {
      name: "get_workflow"
      description: { zh: "getstreamcomplete（nodes + connections）。", en: "Get full details of a specific workflow (nodes + connections)." }
      parameters: [
        { name: "workflow_id", description: { zh: "stream ID", en: "Workflow ID" }, type: "string", required: true }
      ]
    }

    {
      name: "create_workflow"
      description: {
        zh: '''
createstream。

parametersdescription：
- nodes: JSON arraystring（recommendedobjectarray，letauto stringify）
- connections: JSON arraystring（up）

nodetype（node.type）：
- trigger / execute / condition / logic / extract

Execute node：
- actionType: tool（e.g. "execute_shell" / "list_files" / "get_system_setting" ...）
- actionConfig: toolparametersobject，support ParameterValue（staticvalue/nodereference）

Condition node：
- left/right: ParameterValue
- operator: EQ/NE/GT/GTE/LT/LTE/CONTAINS/NOT_CONTAINS/IN/NOT_IN

Logic node：
- operator: AND/OR

Extract（）node：
- description：node.type yes "extract"（olddata），morenear“/node”。
- source: ParameterValue（partialmodenotneedwant，e.g. RANDOM_INT）
- mode:
  - REGEX：correct
    - expression: correct
    - group/defaultValue optional
  - JSON：JSON path
    - expression: JSON path（simpleactuallynow）
    - defaultValue optional
  - SUB：string
    - startIndex: startstartdown
    - length: long（-1 toend）
    - defaultValue optional
  - CONCAT：string
    - others: ParameterValue[]（byitemlist）
  - RANDOM_INT：
    - randomMin/randomMax
    - useFixed: yesnousingvalue（optional）
    - fixedValue: （optional，only useFixed=true when；outputforstring）
  - RANDOM_STRING：string
    - randomStringLength: long
    - randomStringCharset: （optional，default）
    - useFixed: yesnousingvalue（optional）
    - fixedValue: string（optional，only useFixed=true when）
'''
        en: '''
Create a workflow.

Parameter notes:
- nodes: JSON array string (recommended: pass object arrays and let the wrapper stringify)
- connections: JSON array string (same as above)

Node types (node.type):
- trigger / execute / condition / logic / extract

Execute node:
- actionType: tool name (e.g. "execute_shell" / "list_files" / "get_system_setting" ...)
- actionConfig: tool parameter object, supports ParameterValue (static value / node reference)

Condition node:
- left/right: ParameterValue
- operator: EQ/NE/GT/GTE/LT/LTE/CONTAINS/NOT_CONTAINS/IN/NOT_IN

Logic node:
- operator: AND/OR

Extract (operator) node:
- Note: node.type is still "extract" for backward compatibility, but it behaves like an "operator" node.
- source: ParameterValue (not required for some modes like RANDOM_INT)
- mode:
  - REGEX: regex extraction
    - expression: regex pattern
    - group/defaultValue are optional
  - JSON: JSON path extraction
    - expression: JSON path (simplified)
    - defaultValue optional
  - SUB: substring
    - startIndex
    - length (-1 means to end)
    - defaultValue optional
  - CONCAT: string concatenation
    - others: ParameterValue[]
  - RANDOM_INT: random integer
    - randomMin/randomMax
    - useFixed: whether to use a fixed value (optional)
    - fixedValue: fixed integer (optional, only effective when useFixed=true; output is still a numeric string)
  - RANDOM_STRING: random string
    - randomStringLength
    - randomStringCharset (optional, default: alphanumeric)
    - useFixed: whether to use a fixed value (optional)
    - fixedValue: fixed string (optional, only effective when useFixed=true)
'''
      }
      parameters: [
        { name: "name", description: { zh: "streamname", en: "Workflow name" }, type: "string", required: true }
        { name: "description", description: { zh: "streamdescription（optional）", en: "Workflow description (optional)" }, type: "string", required: false }
        { name: "nodes", description: { zh: "optional，node JSON arraystring（ornodearray，by stringify）", en: "Optional. Nodes JSON array string (or pass an array and the wrapper will stringify)." }, type: "string", required: false }
        { name: "connections", description: { zh: "optional， JSON arraystring（orarray，by stringify）", en: "Optional. Connections JSON array string (or pass an array and the wrapper will stringify)." }, type: "string", required: false }
        { name: "enabled", description: { zh: "optional，yesnoenable（default true）", en: "Optional. Whether to enable (default: true)." }, type: "boolean", required: false }
      ]
    }

    {
      name: "update_workflow"
      description: {
        zh: '''
updatestream。

note：update_workflow  nodes / connections yes“”。
- youonlyitsmediumpartial，recommendedusing patch_workflow。
- or：get_workflow timeoldend -> localnewarray（notpartial）-> update_workflow nexttime。
'''
        en: '''
Update a workflow.

Note: nodes/connections in update_workflow are full overwrites.
- If you only change part of them, prefer patch_workflow.
- Or: call get_workflow to fetch the old structure -> build new arrays locally (keeping unchanged parts) -> call update_workflow once.
'''
      }
      parameters: [
        { name: "workflow_id", description: { zh: "stream ID", en: "Workflow ID" }, type: "string", required: true }
        { name: "name", description: { zh: "optional，newname", en: "Optional. New name." }, type: "string", required: false }
        { name: "description", description: { zh: "optional，newdescription", en: "Optional. New description." }, type: "string", required: false }
        { name: "nodes", description: { zh: "optional，node JSON arraystring（）", en: "Optional. Nodes JSON array string (full overwrite)." }, type: "string", required: false }
        { name: "connections", description: { zh: "optional， JSON arraystring（）", en: "Optional. Connections JSON array string (full overwrite)." }, type: "string", required: false }
        { name: "enabled", description: { zh: "optional，yesnoenable", en: "Optional. Whether to enable." }, type: "boolean", required: false }
      ]
    }

    {
      name: "patch_workflow"
      description: {
        zh: '''
updatestream（ patch）。

using node_patches / connection_patches  JSON arraystring：
- op: add | update | remove
- id: optional
- node / connection: object

description：
- add： node/connection
- update： id or node.id/connection.id
- remove： id
'''
        en: '''
Patch a workflow (incremental update).

Use node_patches / connection_patches as JSON array strings:
- op: add | update | remove
- id: optional
- node / connection: object

Notes:
- add: must provide node/connection
- update: must provide id OR node.id/connection.id
- remove: must provide id
'''
      }
      parameters: [
        { name: "workflow_id", description: { zh: "stream ID", en: "Workflow ID" }, type: "string", required: true }
        { name: "name", description: { zh: "optional，newname", en: "Optional. New name." }, type: "string", required: false }
        { name: "description", description: { zh: "optional，newdescription", en: "Optional. New description." }, type: "string", required: false }
        { name: "enabled", description: { zh: "optional，yesnoenable", en: "Optional. Whether to enable." }, type: "boolean", required: false }
        { name: "node_patches", description: { zh: "optional，node patch JSON arraystring", en: "Optional. Node patch JSON array string." }, type: "string", required: false }
        { name: "connection_patches", description: { zh: "optional， patch JSON arraystring", en: "Optional. Connection patch JSON array string." }, type: "string", required: false }
      ]
    }

    {
      name: "delete_workflow"
      description: { zh: "deletestream。", en: "Delete a specific workflow." }
      parameters: [
        { name: "workflow_id", description: { zh: "stream ID", en: "Workflow ID" }, type: "string", required: true }
      ]
    }

    {
      name: "trigger_workflow"
      description: { zh: "triggerstream（whenat UI manualtrigger）。", en: "Trigger execution of a workflow (equivalent to manual trigger in UI)." }
      parameters: [
        { name: "workflow_id", description: { zh: "stream ID", en: "Workflow ID" }, type: "string", required: true }
      ]
    }
  ]
}
*/
var __rest = (this && this.__rest) || function (s, e) {
    var t = {};
    for (var p in s) if (Object.prototype.hasOwnProperty.call(s, p) && e.indexOf(p) < 0)
        t[p] = s[p];
    if (s != null && typeof Object.getOwnPropertySymbols === "function")
        for (var i = 0, p = Object.getOwnPropertySymbols(s); i < p.length; i++) {
            if (e.indexOf(p[i]) < 0 && Object.prototype.propertyIsEnumerable.call(s, p[i]))
                t[p[i]] = s[p[i]];
        }
    return t;
};
/// <reference path="./types/index.d.ts" />
const WorkflowIntegration = (function () {
    async function usage_advice(_params) {
        return {
            success: true,
            message: " workflow tool METADATA medium usage_advice description：includingnode/ schema、branch condition 、triggertypeandconfiguration。suggestedinscriptinsideusing Tools.Workflow.getAll/get/create/update/patch/delete/trigger etc.method。"
        };
    }
    /**
     */
    async function get_all_workflows() {
        const data = await Tools.Workflow.getAll();
        return {
            success: true,
            message: "successgetstreamlist",
            data
        };
    }
    /**
     * @returns createresult
     */
    async function create_workflow(params) {
        const data = await Tools.Workflow.create(params.name, params.description || "", params.nodes || null, params.connections || null, params.enabled);
        return {
            success: true,
            message: "successcreatestream",
            data
        };
    }
    /**
     * @param params getparameters
     */
    async function get_workflow(params) {
        const data = await Tools.Workflow.get(params.workflow_id);
        return {
            success: true,
            message: "successgetstream",
            data
        };
    }
    /**
     * @param params updateparameters
     * @returns updateresult
     */
    async function update_workflow(params) {
        const { workflow_id } = params, updates = __rest(params, ["workflow_id"]);
        const data = await Tools.Workflow.update(workflow_id, updates);
        return {
            success: true,
            message: "successupdatestream",
            data
        };
    }
    /**
     * @param params patch parameters
     * @returns updateresult
     */
    async function patch_workflow(params) {
        const { workflow_id } = params, patch = __rest(params, ["workflow_id"]);
        const data = await Tools.Workflow.patch(workflow_id, patch);
        return {
            success: true,
            message: "successupdatestream",
            data
        };
    }
    /**
     * @param params deleteparameters
     * @returns deleteresult
     */
    async function delete_workflow(params) {
        const data = await Tools.Workflow['delete'](params.workflow_id);
        return {
            success: true,
            message: "successdeletestream",
            data
        };
    }
    /**
     * @param params triggerparameters
     */
    async function trigger_workflow(params) {
        const data = await Tools.Workflow.trigger(params.workflow_id);
        return {
            success: true,
            message: "successtriggerstream",
            data
        };
    }
    /**
     * @param params functionparameters
     */
    async function wrapToolExecution(func, params) {
        try {
            const result = await func(params);
            complete(result);
        }
        catch (error) {
            console.error(`Tool ${func.name} failed unexpectedly`, error);
            complete({ success: false, message: String(error && error.message ? error.message : error) });
        }
    }
    return {
        usage_advice: (params) => wrapToolExecution(usage_advice, params),
        get_all_workflows: () => wrapToolExecution(get_all_workflows, {}),
        create_workflow: (params) => wrapToolExecution(create_workflow, params),
        get_workflow: (params) => wrapToolExecution(get_workflow, params),
        update_workflow: (params) => wrapToolExecution(update_workflow, params),
        patch_workflow: (params) => wrapToolExecution(patch_workflow, params),
        delete_workflow: (params) => wrapToolExecution(delete_workflow, params),
        trigger_workflow: (params) => wrapToolExecution(trigger_workflow, params)
    };
})();
exports.usage_advice = WorkflowIntegration.usage_advice;
exports.get_all_workflows = WorkflowIntegration.get_all_workflows;
exports.create_workflow = WorkflowIntegration.create_workflow;
exports.get_workflow = WorkflowIntegration.get_workflow;
exports.update_workflow = WorkflowIntegration.update_workflow;
exports.patch_workflow = WorkflowIntegration.patch_workflow;
exports.delete_workflow = WorkflowIntegration.delete_workflow;
exports.trigger_workflow = WorkflowIntegration.trigger_workflow;
