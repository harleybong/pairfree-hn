package io.github.omegadestroyer.pairfree.protocol.edifier

/** One simple button gesture: F0 [combine] reads it, F1 [combine, value] sets it. */
public class EdifierControlGroup(public val combine: Int, public val side: String, public val options: List<Pair<Int, String>>)

/**
 * The simple button gestures of every productIndex (D8 byte 16), from getControlSettingOptions in Edifier Connect.
 * Multi-select bitmask and external-data gestures are not here; they stay unbuilt until a device report confirms them.
 */
public object EdifierControl {
    private val table: Map<Int, List<EdifierControlGroup>> by lazy {
        (DATA1 + DATA2 + DATA3).lineSequence().filter { it.isNotBlank() }.groupBy(
            { it.substringBefore('|').toInt() },
            { line ->
                val parts = line.split('|')
                EdifierControlGroup(parts[1].toInt(), parts[2], parts[3].split(',').map {
                    it.substringBefore(':').toInt() to it.substringAfter(':')
                })
            },
        )
    }

    public fun groups(productIndex: Int): List<EdifierControlGroup> = table[productIndex].orEmpty()

    private const val DATA1: String = """
1|1|left|1:monitor_mode_switch,2:play_pause,3:previous_track,4:volume_up,5:voice_assistant
1|2|right|1:monitor_mode_switch,2:play_pause,3:next_track,4:volume_down,5:voice_assistant
2|1|left|1:play_pause,2:previous_track,3:volume_up,4:voice_assistant
2|2|right|1:play_pause,2:next_track,3:volume_down,4:voice_assistant
3|1|left|1:noise_cancellation_on,2:play_pause,3:previous_track,4:voice_assistant
3|2|right|1:noise_cancellation_on,2:play_pause,3:next_track,4:voice_assistant
4|1|left|1:mode_selection,2:previous_track,3:volume_up,4:play_pause,5:voice_assistant
4|2|right|1:mode_selection,2:next_track,3:volume_down,4:play_pause,5:voice_assistant
5|1|left|1:play_pause,2:volume_up,3:previous_track,4:voice_assistant,5:game_mode
5|3|left|1:play_pause,2:volume_up,3:previous_track,4:voice_assistant,5:game_mode
5|2|right|1:play_pause,2:volume_down,3:next_track,4:voice_assistant,5:game_mode
5|4|right|1:play_pause,2:volume_down,3:next_track,4:voice_assistant,5:game_mode
6|1|left|1:play_pause,2:volume_up,3:previous_track,4:voice_assistant,5:game_mode,6:noise_cancellation_mode
6|3|left|1:play_pause,2:volume_up,3:previous_track,4:voice_assistant,5:game_mode,6:noise_cancellation_mode
6|2|right|1:play_pause,2:volume_down,3:next_track,4:voice_assistant,5:game_mode,6:noise_cancellation_mode
6|4|right|1:play_pause,2:volume_down,3:next_track,4:voice_assistant,5:game_mode,6:noise_cancellation_mode
8|1|left|1:play_pause,2:volume_up,3:previous_track,4:next_track,5:game_mode,6:voice_assistant,7:noise_cancellation_mode
8|3|left|1:play_pause,2:volume_up,3:previous_track,4:next_track,5:game_mode,6:voice_assistant,7:noise_cancellation_mode
8|2|right|1:play_pause,2:volume_down,3:previous_track,4:next_track,5:game_mode,6:voice_assistant,7:noise_cancellation_mode
8|4|right|1:play_pause,2:volume_down,3:previous_track,4:next_track,5:game_mode,6:voice_assistant,7:noise_cancellation_mode
9|1|left|1:noise_cancellation_mode,2:previous_track,3:volume_up,4:play_pause,5:voice_assistant,6:game_mode
9|3|left|1:noise_cancellation_mode,2:previous_track,3:volume_up,4:play_pause,5:voice_assistant,6:game_mode
9|2|right|1:noise_cancellation_mode,2:next_track,3:volume_down,4:play_pause,5:voice_assistant,6:game_mode
9|4|right|1:noise_cancellation_mode,2:next_track,3:volume_down,4:play_pause,5:voice_assistant,6:game_mode
10|5|both|1:play_pause,2:game_mode,3:sound_effect_switch,4:voice_assistant
10|6|both|1:play_pause,2:game_mode,3:sound_effect_switch,4:voice_assistant
12|21|call|1:neither,2:reject_a_call,3:mute_unmute_a_call
12|22|call|1:neither,2:reject_a_call,3:mute_unmute_a_call
12|23|call|1:neither,2:reject_a_call,3:mute_unmute_a_call
13|1|left|1:previous_track,2:next_track,3:game_mode,4:volume_up,5:volume_down,6:voice_assistant
13|3|left|1:previous_track,2:next_track,3:game_mode,4:volume_up,5:volume_down,6:voice_assistant
13|8|left|1:previous_track,2:next_track,3:game_mode,4:volume_up,5:volume_down,6:voice_assistant
13|2|right|1:previous_track,2:next_track,3:game_mode,4:volume_up,5:volume_down,6:voice_assistant
13|4|right|1:previous_track,2:next_track,3:game_mode,4:volume_up,5:volume_down,6:voice_assistant
13|9|right|1:previous_track,2:next_track,3:game_mode,4:volume_up,5:volume_down,6:voice_assistant
14|1|left|1:play_pause,2:previous_track,3:next_track,4:game_mode,5:voice_assistant
"""

    private const val DATA2: String = """
14|3|left|1:play_pause,2:previous_track,3:next_track,4:game_mode,5:voice_assistant
14|2|right|1:play_pause,2:previous_track,3:next_track,4:game_mode,5:voice_assistant
14|4|right|1:play_pause,2:previous_track,3:next_track,4:game_mode,5:voice_assistant
16|7|both|1:voice_assistant
24|1|left|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
24|3|left|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
24|8|left|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
24|2|right|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
24|4|right|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
24|9|right|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
27|1|left|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:game_mode,7:voice_assistant
27|3|left|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:game_mode,7:voice_assistant
27|2|right|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:game_mode,7:voice_assistant
27|4|right|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:game_mode,7:voice_assistant
29|1|left|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:voice_assistant,7:game_mode
29|3|left|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:voice_assistant,7:game_mode
29|8|left|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:voice_assistant,7:game_mode
29|2|right|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:voice_assistant,7:game_mode
29|4|right|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:voice_assistant,7:game_mode
29|9|right|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:voice_assistant,7:game_mode
38|1|left|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:sound_modes,8:voice_assistant
38|3|left|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:sound_modes,8:voice_assistant
38|8|left|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:sound_modes,8:voice_assistant
38|2|right|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:sound_modes,8:voice_assistant
38|4|right|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:sound_modes,8:voice_assistant
38|9|right|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:sound_modes,8:voice_assistant
44|1|left|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
44|3|left|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
44|2|right|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
44|4|right|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
46|1|left|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:noise_cancellation_mode,8:sound_modes,9:voice_assistant
46|3|left|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:noise_cancellation_mode,8:sound_modes,9:voice_assistant
46|2|right|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:noise_cancellation_mode,8:sound_modes,9:voice_assistant
46|4|right|1:none,2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:noise_cancellation_mode,8:sound_modes,9:voice_assistant
47|10|both|1:play_pause,2:bluetooth_2_4ghz_bluetooth_mode_switch,3:music_game_mode_switch
47|5|both|1:play_pause,2:bluetooth_2_4ghz_bluetooth_mode_switch,3:music_game_mode_switch
"""

    private const val DATA3: String = """
47|6|both|1:play_pause,2:bluetooth_2_4ghz_bluetooth_mode_switch,3:music_game_mode_switch
50|1|left|2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
50|3|left|2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
50|2|right|2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
50|4|right|2:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
51|1|left|1:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
51|3|left|1:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
51|2|right|1:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
51|4|right|1:play_pause,3:previous_track,4:next_track,5:volume_up,6:volume_down,7:game_mode,8:voice_assistant
52|1|left|1:none,3:play_pause,4:previous_track,5:next_track,6:volume_up,7:volume_down,8:noise_cancellation_mode,9:sound_modes,10:voice_assistant
52|3|left|1:none,3:play_pause,4:previous_track,5:next_track,6:volume_up,7:volume_down,8:noise_cancellation_mode,9:sound_modes,10:voice_assistant
52|8|left|1:none,3:play_pause,4:previous_track,5:next_track,6:volume_up,7:volume_down,8:noise_cancellation_mode,9:sound_modes,10:voice_assistant
52|2|right|1:none,3:play_pause,4:previous_track,5:next_track,6:volume_up,7:volume_down,8:noise_cancellation_mode,9:sound_modes,10:voice_assistant
52|4|right|1:none,3:play_pause,4:previous_track,5:next_track,6:volume_up,7:volume_down,8:noise_cancellation_mode,9:sound_modes,10:voice_assistant
52|9|right|1:none,3:play_pause,4:previous_track,5:next_track,6:volume_up,7:volume_down,8:noise_cancellation_mode,9:sound_modes,10:voice_assistant
54|5|both|1:none,2:voice_assistant,3:photo
56|1|left|1:none,2:play_pause,3:previous_track,4:next_track,5:game_mode,6:volume_up,7:volume_down,8:voice_assistant,9:photo
56|3|left|1:none,2:play_pause,3:previous_track,4:next_track,5:game_mode,6:volume_up,7:volume_down,8:voice_assistant,9:photo
56|2|right|1:none,2:play_pause,3:previous_track,4:next_track,5:game_mode,6:volume_up,7:volume_down,8:voice_assistant,9:photo
56|4|right|1:none,2:play_pause,3:previous_track,4:next_track,5:game_mode,6:volume_up,7:volume_down,8:voice_assistant,9:photo
58|1|left|1:none,2:play_pause,3:previous_track,4:next_track,5:game_mode,6:voice_assistant,7:volume_up,8:volume_down,9:photo
58|3|left|1:none,2:play_pause,3:previous_track,4:next_track,5:game_mode,6:voice_assistant,7:volume_up,8:volume_down,9:photo
58|2|right|1:none,2:play_pause,3:previous_track,4:next_track,5:game_mode,6:voice_assistant,7:volume_up,8:volume_down,9:photo
58|4|right|1:none,2:play_pause,3:previous_track,4:next_track,5:game_mode,6:voice_assistant,7:volume_up,8:volume_down,9:photo
60|1|left|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:sound_modes,7:voice_assistant
60|3|left|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:sound_modes,7:voice_assistant
60|8|left|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:sound_modes,7:voice_assistant
60|2|right|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:sound_modes,7:voice_assistant
60|4|right|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:sound_modes,7:voice_assistant
60|9|right|1:play_pause,2:previous_track,3:next_track,4:volume_up,5:volume_down,6:sound_modes,7:voice_assistant
61|1|left|1:play_pause,2:previous_track,3:next_track,4:game_mode,5:voice_assistant
61|3|left|1:play_pause,2:previous_track,3:next_track,4:game_mode,5:voice_assistant
61|2|right|1:play_pause,2:previous_track,3:next_track,4:game_mode,5:photo
61|4|right|1:play_pause,2:previous_track,3:next_track,4:game_mode,5:voice_assistant
62|5|both|1:play_pause,2:mode_switch,3:sound_effect_switch
62|6|both|1:play_pause,2:mode_switch,3:sound_effect_switch
62|10|both|1:play_pause,2:mode_switch,3:sound_effect_switch
"""
}
