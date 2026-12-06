package dev.burakbey.jarvis.policy

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The rule list, kept as one JSON document. Every read sees the latest write. */
class CommandRuleStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun rules(): List<CommandRule> {
        val json = prefs.getString(KEY, null) ?: return DefaultRules.all.also(::save)
        cache?.let { (cachedJson, cachedRules) -> if (cachedJson == json) return cachedRules }
        // Only this class writes the document, after validating it; a damaged one falls back to the built-in safe set.
        val rules = runCatching { parse(json) }.getOrDefault(DefaultRules.all)
        cache = json to rules
        return rules
    }

    /** @throws IllegalArgumentException if a rule is invalid; nothing is saved then. */
    fun save(rules: List<CommandRule>) {
        validate(rules)
        prefs.edit().putString(KEY, encode(rules).toString()).commit()
    }

    fun resetToDefaults() = save(DefaultRules.all)

    fun exportJson(): String = encode(rules()).toString(2)

    /** Replaces every rule with the ones in [json]. @throws IllegalArgumentException if it is invalid; nothing is saved then. */
    fun importJson(json: String): List<CommandRule> = parse(json).also(::save)

    companion object {
        private const val PREFS = "command_rules"
        private const val KEY = "rules_json"
        private const val VERSION = 1

        @Volatile private var cache: Pair<String, List<CommandRule>>? = null

        /** Reads and validates a rules document (or a bare array of rules). @throws IllegalArgumentException */
        fun parse(json: String): List<CommandRule> {
            val rules = try {
                val text = json.trim()
                val array = if (text.startsWith("[")) JSONArray(text) else JSONObject(text).getJSONArray("rules")
                (0 until array.length()).map { i ->
                    val o = array.getJSONObject(i)
                    CommandRule(
                        id = o.getString("id"),
                        type = MatchType.valueOf(o.getString("type")),
                        pattern = o.getString("pattern"),
                        action = RuleAction.valueOf(o.getString("action")),
                        note = o.optString("note", ""),
                        enabled = o.optBoolean("enabled", true),
                    )
                }
            } catch (e: JSONException) {
                throw IllegalArgumentException(e.message, e)
            }
            validate(rules)
            return rules
        }

        /** @throws IllegalArgumentException naming the first problem. */
        fun validate(rules: List<CommandRule>) {
            val ids = HashSet<String>()
            for (rule in rules) {
                require(rule.id.isNotBlank()) { "A rule has no id." }
                require(ids.add(rule.id)) { "Two rules have the id ${rule.id}." }
                require(rule.pattern.isNotBlank()) { "Rule ${rule.id} has no pattern." }
                when (rule.type) {
                    MatchType.REGEX -> Regex(rule.pattern)
                    MatchType.PATH -> require(rule.pattern.trim().startsWith("/")) { "Rule ${rule.id}: a path must start with /." }
                    else -> Unit
                }
            }
        }

        private fun encode(rules: List<CommandRule>) = JSONObject()
            .put("version", VERSION)
            .put("rules", JSONArray(rules.map {
                JSONObject().put("id", it.id).put("type", it.type.name).put("pattern", it.pattern)
                    .put("action", it.action.name).put("note", it.note).put("enabled", it.enabled)
            }))
    }
}

/** The process-wide policy. It reads the store on every check, so edits apply to the next command. */
object CommandPolicies {
    @Volatile private var policy: CommandPolicy? = null

    fun get(context: Context): CommandPolicy = policy ?: synchronized(this) {
        policy ?: run {
            val app = context.applicationContext
            val store = CommandRuleStore(app)
            // /data/data/<pkg> and /sdcard/Android/data/<pkg> are covered by path normalisation.
            val dirs = listOfNotNull(app.dataDir.path, app.filesDir.parent, app.getExternalFilesDir(null)?.parent)
            CommandPolicy(store::rules, dirs.distinct())
        }.also { policy = it }
    }
}
