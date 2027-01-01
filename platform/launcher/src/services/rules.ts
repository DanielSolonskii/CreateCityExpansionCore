import { openRules } from "../../../website/public/rules.js";
import rules from "../../../website/public/server-rules.md?raw";
import "../../../website/public/rules.css";

export function showServerRules() {
  return openRules(rules);
}
