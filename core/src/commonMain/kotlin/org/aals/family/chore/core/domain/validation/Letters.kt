package org.aals.family.chore.core.domain.validation

/** A letter, or a mark written on one: Arabic vowel marks and Hindi vowel signs are separate characters. */
internal fun Char.isLetterOrMark(): Boolean =
    isLetter() || category == CharCategory.NON_SPACING_MARK || category == CharCategory.COMBINING_SPACING_MARK
