package cn.ianzb.hyperrefine.hook.phrase

import android.app.Activity
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import android.text.InputFilter
import android.widget.EditText
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Modifier

class PhraseLimitHook : BaseHook() {

    override val key: String = PhraseLimitKeys.UNLOCK_LIMIT

    override fun init() {
        val loader = target.classLoader
        val inputMethodUtil = Reflect.findClass("com.miui.inputmethod.InputMethodUtil", loader)
        val phraseListSize = Reflect.findField(inputMethodUtil, "sPhraseListSize")
        check(
            Modifier.isStatic(phraseListSize.modifiers) &&
                phraseListSize.type == Int::class.javaPrimitiveType
        ) {
            "$tag: unexpected sPhraseListSize field"
        }
        val queryPhrase = Reflect.findMethod(inputMethodUtil, "queryPhrase", Context::class.java)
        check(
            Modifier.isStatic(queryPhrase.modifiers) &&
                ArrayList::class.java.isAssignableFrom(queryPhrase.returnType)
        ) {
            "$tag: unexpected queryPhrase signature"
        }

        val clipboardManager = Reflect.findClass("com.miui.inputmethod.MiuiClipboardManager", loader)
        val jsonToBeanList = Reflect.findMethod(clipboardManager, "jsonToBeanList", String::class.java)
        check(
            Modifier.isStatic(jsonToBeanList.modifiers) &&
                List::class.java.isAssignableFrom(jsonToBeanList.returnType)
        ) {
            "$tag: unexpected jsonToBeanList signature"
        }

        val clipboardModel = Reflect.findClass("com.miui.inputmethod.ClipboardContentModel", loader)
        val toJsonObject = Reflect.findMethod(clipboardModel, "toJSONObject")
        check(
            !Modifier.isStatic(toJsonObject.modifiers) &&
                toJsonObject.returnType == JSONObject::class.java
        ) {
            "$tag: unexpected toJSONObject signature"
        }

        val clipboardHelper = Reflect.findClass("N1.c", loader)
        val buildClipboardJson = Reflect.findMethod(
            clipboardHelper,
            "e",
            Context::class.java,
            SQLiteDatabase::class.java,
            clipboardModel,
            String::class.java,
        )
        check(
            !Modifier.isStatic(buildClipboardJson.modifiers) &&
                buildClipboardJson.returnType == String::class.java
        ) {
            "$tag: unexpected clipboard json builder signature"
        }

        val addPhraseActivity = Reflect.findClass("com.miui.phrase.AddPhraseActivity", loader)
        val onCreate = Reflect.findMethod(addPhraseActivity, "onCreate", Bundle::class.java)
        check(
            !Modifier.isStatic(onCreate.modifiers) &&
                onCreate.returnType == Void.TYPE
        ) {
            "$tag: unexpected AddPhraseActivity.onCreate signature"
        }
        val editTextField = Reflect.findField(addPhraseActivity, "s")
        check(
            !Modifier.isStatic(editTextField.modifiers) &&
                !Modifier.isFinal(editTextField.modifiers) &&
                EditText::class.java.isAssignableFrom(editTextField.type)
        ) {
            "$tag: unexpected AddPhraseActivity text field"
        }

        phraseListSize.setInt(null, 0)
        HookHelper.hookAfter(queryPhrase) {
            runCatching { phraseListSize.setInt(null, 0) }
                .onFailure { error -> HookHelper.log("$tag: reset phrase list size failed", error) }
        }

        HookHelper.hookBefore(buildClipboardJson) { param ->
            val newModel = param.args.getOrNull(2)
            val oldJson = param.args.getOrNull(3) as? String
            val rebuilt = runCatching {
                val oldModels = if (!oldJson.isNullOrEmpty()) {
                    Reflect.callStaticMethod(clipboardManager, "jsonToBeanList", oldJson) as? List<*>
                        ?: error("clipboard history decode returned null")
                } else {
                    null
                }
                val models = PhraseClipboardPolicy.orderedModels(newModel, oldModels)
                val array = JSONArray()
                for (model in models) {
                    array.put(Reflect.callMethod(model, "toJSONObject"))
                }
                array.toString()
            }.onFailure { error ->
                HookHelper.log("$tag: rebuild clipboard json failed", error)
            }.getOrNull()
            if (rebuilt != null) param.setResultValue(rebuilt)
        }

        HookHelper.hookAfter(onCreate) { param ->
            val activity = param.thisObject as? Activity ?: return@hookAfter
            runCatching {
                val editText = editTextField.get(activity) as? EditText ?: return@runCatching
                editText.setFilters(arrayOf<InputFilter>(InputFilter.LengthFilter(Int.MAX_VALUE)))
            }.onFailure { error ->
                HookHelper.log("$tag: relax phrase edit length filter failed", error)
            }
        }
    }
}
