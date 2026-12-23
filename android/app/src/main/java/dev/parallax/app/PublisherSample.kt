package dev.parallax.app

/** Fictional mastheads for the offline edition. No details from the live web. */
internal fun Story.withSampleProfiles(): Story {
    val ledger = sources.first().publisher
    fun masthead(name: String, sister: String): PublisherProfile {
        fun fact(field: PublisherField, value: String, text: String) =
            PublisherFinding(field, value, text, "", "$name · Sample masthead", "2025-06-01")
        return PublisherProfile(name, listOf(
            fact(PublisherField.COUNTRY, "United States", "$name is published in the United States."),
            fact(PublisherField.LANGUAGE, "English", "We publish in English every morning."),
            fact(PublisherField.OWNER, "Harbor Press Group", "$name is owned by Harbor Press Group."),
            fact(PublisherField.FUNDING, "subscriptions and advertising", "We rely on subscriptions and advertising to fund our newsroom."),
            fact(PublisherField.EDITORIAL, "Editors choose stories", "Editors choose stories without input from advertisers."),
            fact(PublisherField.CORRECTIONS, "Corrections appear below the article", "Corrections appear below the article with the date of each change."),
            fact(PublisherField.SISTERS, sister, "Our sister publication is $sister.")
        ))
    }
    return copy(profiles = listOf(masthead(seed.publisher, ledger), masthead(ledger, seed.publisher)))
}
