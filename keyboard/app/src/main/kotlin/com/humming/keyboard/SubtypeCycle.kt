/*
 * Copyright 2026 Humming contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package com.humming.keyboard

/** Cycles next/previous active language subtype with wraparound (SubtypeCycleTest). */
object SubtypeCycle {
    fun <T> next(list: List<T>, active: T?): T? = step(list, active, 1)
    fun <T> previous(list: List<T>, active: T?): T? = step(list, active, -1)
    private fun <T> step(list: List<T>, active: T?, by: Int): T? = when {
        list.isEmpty() -> null
        else -> list.indexOf(active).let { i -> if (i < 0) list.first() else list[(i + by + list.size) % list.size] }
    }
}
