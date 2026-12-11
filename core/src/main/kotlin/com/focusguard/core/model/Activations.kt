package com.focusguard.core.model

fun Activation.timing(): Timing? = when (this) {
    Activation.Always -> AlwaysOn
    is Activation.Scheduled -> OnSchedule(schedule)
    is Activation.Limited -> null
}
