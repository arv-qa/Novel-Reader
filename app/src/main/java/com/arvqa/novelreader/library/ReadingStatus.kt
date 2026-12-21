package com.arvqa.novelreader.library

/** Where the reader is with a novel. A novel with no status saved is [Reading]. */
enum class ReadingStatus(val label: String) {
    Reading("Reading"),
    Completed("Completed"),
    OnHold("On Hold"),
    Dropped("Dropped"),
    PlanToRead("Plan to Read"),
    ;

    companion object {
        /** The status saved as [name], or [Reading] for none or one this version doesn't know. */
        fun from(name: String?): ReadingStatus = entries.firstOrNull { it.name == name } ?: Reading
    }
}
