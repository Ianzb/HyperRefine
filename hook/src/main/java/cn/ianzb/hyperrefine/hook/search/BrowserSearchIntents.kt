/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cn.ianzb.hyperrefine.hook.search

import android.app.SearchManager
import android.content.Intent
import android.net.Uri

object BrowserSearchIntents {

    fun create(target: BrowserSearchTarget): Intent = Intent().apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        when (target) {
            is BrowserSearchTarget.System -> {
                action = Intent.ACTION_WEB_SEARCH
                putExtra(SearchManager.QUERY, target.query)
            }
            is BrowserSearchTarget.OpenUrl -> {
                action = Intent.ACTION_VIEW
                data = Uri.parse(target.url)
            }
        }
    }
}
