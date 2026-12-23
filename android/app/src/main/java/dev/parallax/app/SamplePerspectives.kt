package dev.parallax.app

/** The shared edition's claim and detail indices must still point at the same passages. */
internal fun Story.withSamplePerspectives(): Story {
    val (ledger, daily, resolution) = sources
    val reports = listOf(
        ledger.copy(
            title = "Free Saturday rides to cost city $2 million",
            sentences = ledger.sentences + "Mayor Lena Ortiz said, “The council’s vote is a major victory for riders.”"
        ),
        daily.copy(
            title = "Saturday bus trial leaves express riders paying full fare",
            sentences = daily.sentences + listOf(
                "Mayor Lena Ortiz said the council had voted to help weekend workers.",
                "“Now I can afford to take the early shift,” said Mia Chen, a hospital cook.",
                "The trial could reduce emissions if more commuters leave their cars at home."
            )
        ),
        resolution.copy(
            title = "Temporary waiver of Saturday fares on local routes",
            sentences = resolution.sentences + "The City Budget Office must certify each request for reimbursement."
        )
    )
    val findings = Perspectives(
        headlines = listOf(
            HeadlineFocus(-1, "free Saturday bus rides", Angle.SOCIAL),
            HeadlineFocus(0, "$2 million", Angle.ECONOMIC),
            HeadlineFocus(1, "express riders paying full fare", Angle.SOCIAL),
            HeadlineFocus(2, "Temporary waiver", Angle.LEGAL)
        ),
        frames = listOf(
            FrameFinding(Angle.ECONOMIC, PassageRef(-1, 1)),
            FrameFinding(Angle.ECONOMIC, PassageRef(0, 1)),
            FrameFinding(Angle.ECONOMIC, PassageRef(1, 1)),
            FrameFinding(Angle.ECONOMIC, PassageRef(2, 1)),
            FrameFinding(Angle.SOCIAL, PassageRef(-1, 0)),
            FrameFinding(Angle.SOCIAL, PassageRef(1, 5)),
            FrameFinding(Angle.POLITICAL, PassageRef(0, 3)),
            FrameFinding(Angle.POLITICAL, PassageRef(1, 4)),
            FrameFinding(Angle.ENVIRONMENTAL, PassageRef(1, 6)),
            FrameFinding(Angle.LEGAL, PassageRef(2, 0))
        ),
        voices = listOf(
            VoiceFinding("Harbor Transit", VoiceMode.MENTION, PassageRef(-1, 0)),
            VoiceFinding("Harbor Transit", VoiceMode.MENTION, PassageRef(1, 3)),
            VoiceFinding("Lena Ortiz", VoiceMode.QUOTE, PassageRef(0, 3)),
            VoiceFinding("Lena Ortiz", VoiceMode.PARAPHRASE, PassageRef(1, 4)),
            VoiceFinding("Mia Chen", VoiceMode.QUOTE, PassageRef(1, 5)),
            VoiceFinding("City Budget Office", VoiceMode.MENTION, PassageRef(2, 3))
        ),
        language = listOf(
            LanguageFinding("will cost", Wording.ASSERTION, PassageRef(-1, 1)),
            LanguageFinding("expect Saturday ridership to rise 20%", Wording.ESTIMATE, PassageRef(-1, 2)),
            LanguageFinding("according to the Harbor Post", Wording.ATTRIBUTION, PassageRef(0, 1)),
            LanguageFinding("a major victory for riders", Wording.EVALUATION, PassageRef(0, 3)),
            LanguageFinding("could reduce emissions", Wording.SPECULATION, PassageRef(1, 6)),
            LanguageFinding("Saturday fares are waived on local routes only", Wording.ASSERTION, PassageRef(2, 0))
        )
    )
    return copy(sources = reports, perspectives = findings)
}
