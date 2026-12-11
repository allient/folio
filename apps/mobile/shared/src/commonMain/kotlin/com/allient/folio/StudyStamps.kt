package com.allient.folio

/** Stamps for study fields: medical, science, teaching and music. */
internal object StudyStamps {
    val all: List<Stamps.Stamp> = StudyStampsMedical.all + StudyStampsScience.all + StudyStampsTeaching.all + StudyStampsMusic.all
}
