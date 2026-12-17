package com.zyro.vpn.config

import android.content.Context
import com.zyro.vpn.utils.SecurePrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray

class ConfigStore private constructor(ctx: Context) {
    private val prefs = SecurePrefs.get(ctx)
    private val _configs = MutableStateFlow(load())
    private val _selected = MutableStateFlow(prefs.getString("selected", null))
    val configs: StateFlow<List<ProxyConfig>> = _configs
    val selectedId: StateFlow<String?> = _selected

    private fun load(): List<ProxyConfig> = try {
        val a = JSONArray(prefs.getString("configs", "[]"))
        (0 until a.length()).map { configFromJson(a.getJSONObject(it)) }
    } catch (e: Exception) { emptyList() }

    @Synchronized private fun persist(list: List<ProxyConfig>) {
        prefs.edit().putString("configs", JSONArray(list.map { it.toJson() }).toString()).apply()
        _configs.value = list
    }

    @Synchronized fun addAll(items: List<ProxyConfig>) {
        persist(_configs.value + items)
        if (_selected.value == null && items.isNotEmpty()) select(items.first().id)
    }

    @Synchronized fun upsert(c: ProxyConfig) {
        val cur = _configs.value
        persist(if (cur.any { it.id == c.id }) cur.map { if (it.id == c.id) c else it } else cur + c)
        if (_selected.value == null) select(c.id)
    }

    @Synchronized fun delete(id: String) {
        persist(_configs.value.filterNot { it.id == id })
        if (_selected.value == id) select(_configs.value.firstOrNull()?.id)
    }

    fun select(id: String?) {
        prefs.edit().putString("selected", id).apply(); _selected.value = id
    }

    fun get(id: String?): ProxyConfig? = _configs.value.firstOrNull { it.id == id }
    fun selected(): ProxyConfig? = get(_selected.value)

    companion object {
        @Volatile private var inst: ConfigStore? = null
        fun get(ctx: Context): ConfigStore = inst ?: synchronized(this) {
            inst ?: ConfigStore(ctx.applicationContext).also { inst = it }
        }
    }
}
