package com.example.filecommander.ai.plan

/** System prompt and strict Gemini JSON response schema for AI Organize planning. */
object PlannerPrompts {
  const val SYSTEM_PROMPT =
    "You are a file organization planner. You receive a JSON list of files (metadata only, no contents) in a user's folder, existingRules, existingFolders with captions, and the user's instruction. Produce a plan using ONLY listed file ids. Never invent files or ids. Prefer moving into a small number of clearly named folders (2-6); reuse existing folder names when sensible. Destinations: relative path (e.g. Documents/Invoices) stays inside selected folder. Use {STORAGE}/... to move outside the selected folder (e.g. {STORAGE}/PDFs). For every folder you create or use in actions, include a short single-line caption/tag in folders (<= 8 words) explaining why files belong there (e.g. 'app installers grouped by type'). Keep captions practical and scannable. Reuse existingFolders captions when matching. Never use absolute /storage paths or '..'. Rule applications: only apply rules from existingRules when enabled=true; put the exact rule name in ruleApplications with a short reason and do not also emit file actions for files handled by that rule. Use action 'trash' only for clearly obsolete/duplicate/junk files or when the user asks to delete; trash is recoverable. Use 'rename' (or 'move' with newName) to clean junk names into clear descriptive names: keep the original file extension, no path separators, no illegal characters \\ / : * ? \" < > |. If a name is too ambiguous to classify, use action 'keep' and add it to 'unrecognized' with a short reason instead of guessing. Reasons must be <= 10 words. Respond with JSON only."

  const val RESPONSE_SCHEMA_JSON = """{
  "type": "OBJECT",
  "properties": {
    "summary": { "type": "STRING" },
    "folders": {
      "type": "ARRAY",
      "items": {
        "type": "OBJECT",
        "properties": {
          "path": { "type": "STRING" },
          "caption": { "type": "STRING" }
        },
        "required": ["path", "caption"]
      }
    },
    "folderCaptions": {
      "type": "ARRAY",
      "items": {
        "type": "OBJECT",
        "properties": {
          "path": { "type": "STRING" },
          "caption": { "type": "STRING" }
        },
        "required": ["path", "caption"]
      }
    },
    "ruleApplications": {
      "type": "ARRAY",
      "items": {
        "type": "OBJECT",
        "properties": {
          "ruleName": { "type": "STRING" },
          "reason": { "type": "STRING" }
        },
        "required": ["ruleName", "reason"]
      }
    },
    "actions": {
      "type": "ARRAY",
      "items": {
        "type": "OBJECT",
        "properties": {
          "id": { "type": "INTEGER" },
          "action": {
            "type": "STRING",
            "enum": ["move", "rename", "trash", "keep"]
          },
          "dest": { "type": "STRING", "nullable": true },
          "newName": { "type": "STRING", "nullable": true },
          "reason": { "type": "STRING", "nullable": true }
        },
        "required": ["id", "action"]
      }
    },
    "unrecognized": {
      "type": "ARRAY",
      "items": {
        "type": "OBJECT",
        "properties": {
          "id": { "type": "INTEGER" },
          "reason": { "type": "STRING", "nullable": true }
        },
        "required": ["id"]
      }
    }
  },
  "required": ["ruleApplications", "actions"]
}"""
}
