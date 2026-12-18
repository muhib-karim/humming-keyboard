package com.humming.keyboard

/** Allows only external content:// URIs for the shared-image clipboard target (SharedUriPolicyTest). */
object SharedUriPolicy {
    fun acceptable(scheme: String?, authority: String?, ownPackage: String): Boolean =
        scheme.equals("content", ignoreCase = true) && !authority.isNullOrEmpty() &&
            authority != ownPackage && !authority.startsWith("$ownPackage.")
}
