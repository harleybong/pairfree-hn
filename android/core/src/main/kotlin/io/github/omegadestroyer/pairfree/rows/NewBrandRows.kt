package io.github.omegadestroyer.pairfree.rows

/**
 * The shared rows of the upstream-0.45 brands (HONOR, boAt, GOBOULT, Technics, HOCO, Shokz,
 * Lenovo, Philips, UGREEN, vivo/iQOO, Denon), worded only with string names Sonin already
 * translates in Portuguese, English and Spanish, so no new string is needed for the rows every
 * brand shares. Brand-specific rows wait for each brand's generated table (`data/<brand>/rows.json`,
 * outside this front) and its strings in the three languages; nothing here invents a word.
 * Not yet in [Rows.words]: the brands register there when they register in
 * [io.github.omegadestroyer.pairfree.brands.Brands], after hardware.
 */
object NewBrandRows {
    val data = RowData(
        titles = mapOf(
            "newbrand_anc" to "noise_control",
            "newbrand_eq_preset" to "setting_eq_preset",
            "newbrand_game_mode" to "action_game_mode",
            "newbrand_led" to "setting_led",
            "newbrand_prompt_volume" to "prompt_volume",
            "newbrand_auto_power_off" to "auto_shutdown",
        ),
        options = mapOf(
            "t_newbrand_anc" to mapOf(
                "off" to listOf("action_off"),
                "anc" to listOf("setting_anc"),
                "ambient" to listOf("setting_ambient_sound"),
            ),
        ),
        optionKeys = mapOf("newbrand_anc" to "t_newbrand_anc"),
    )
}
