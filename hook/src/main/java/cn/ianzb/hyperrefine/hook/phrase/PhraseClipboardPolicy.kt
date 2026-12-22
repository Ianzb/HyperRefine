package cn.ianzb.hyperrefine.hook.phrase

object PhraseClipboardPolicy {

    fun orderedModels(newModel: Any?, oldModels: List<*>?): List<Any> {
        val result = ArrayList<Any>()
        if (newModel != null) result.add(newModel)
        oldModels?.filterNotNullTo(result)
        return result
    }
}
