package com.example.appms.data

/**
 * 与文档一致：若用户输入已含机构名则原样；否则 organizationName + 用户输入。
 */
fun buildPatientGkid(userInput: String, organizationName: String): String {
    val u = userInput.trim()
    if (u.isEmpty()) return u
    val org = organizationName.trim()
    if (org.isNotEmpty() && u.contains(org)) return u
    return org + u
}
