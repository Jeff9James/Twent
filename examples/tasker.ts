/* METADATA
{
  "name": "tasker",
  "description": {
    "zh": "done Tasker plugineventtriggertool，viacan Tasker sendevent。",
    "en": "Integration for triggering Tasker plugin events. This package lets you send events to Tasker."
  },
  "enabledByDefault": false,
  "tools": [
    {
      "name": "trigger_tasker_event",
      "description": {
        "zh": "trigger Tasker event。using task_type eventtype，can arg1..arg5 or args_json。",
        "en": "Trigger a Tasker event. Use task_type to specify the event type. You can pass arg1..arg5 or args_json."
      },
      "parameters": [
        { "name": "task_type", "description": { "zh": "eventtypeidentify", "en": "Event type identifier" }, "type": "string", "required": true },
        { "name": "arg1", "description": { "zh": "optionalparameters1", "en": "Optional argument 1" }, "type": "string", "required": false },
        { "name": "arg2", "description": { "zh": "optionalparameters2", "en": "Optional argument 2" }, "type": "string", "required": false },
        { "name": "arg3", "description": { "zh": "optionalparameters3", "en": "Optional argument 3" }, "type": "string", "required": false },
        { "name": "arg4", "description": { "zh": "optionalparameters4", "en": "Optional argument 4" }, "type": "string", "required": false },
        { "name": "arg5", "description": { "zh": "optionalparameters5", "en": "Optional argument 5" }, "type": "string", "required": false },
        { "name": "args_json", "description": { "zh": "withJSONparameters", "en": "Pass arbitrary parameters as a JSON string" }, "type": "string", "required": false }
      ]
    }
  ]
}
*/
/// <reference path="./types/index.d.ts" />
const TaskerIntegration = (function () {
  async function trigger_tasker_event(params: Tasker.TriggerTaskerEventParams) {
    const data: string = await Tools.Tasker.triggerEvent(params);
    return {
      success: true,
      message: "Tasker eventalreadytrigger",
      data
    };
  }

  async function wrapToolExecution<T>(func: (params: any) => Promise<T>, params?: any) {
    try {
      const result = await func(params || {});
      complete(result);
    } catch (error: any) {
      console.error(`Tool ${func.name} failed unexpectedly`, error);
      complete({ success: false, message: String(error && error.message ? error.message : error) });
    }
  }

  return {
    trigger_tasker_event: (params?: Tasker.TriggerTaskerEventParams) => wrapToolExecution(trigger_tasker_event, params)
  };
})();

exports.trigger_tasker_event = TaskerIntegration.trigger_tasker_event;