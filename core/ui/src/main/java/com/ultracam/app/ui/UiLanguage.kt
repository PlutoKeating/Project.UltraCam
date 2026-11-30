package com.ultracam.app.ui

/**
 * 界面文案与风格名的语言裁决。
 *
 * 资源默认值（`values/`）是中文，`values-en/` 是英文；因此除英语外的所有 locale
 * 都会回落到中文。风格名必须与界面文案走同一套回退规则，否则会出现
 * 「界面中文、风格名英文」或相反的混排。
 */
fun usesChineseResources(language: String): Boolean = language != "en"
