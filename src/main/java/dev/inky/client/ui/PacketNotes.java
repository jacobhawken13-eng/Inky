package dev.inky.client.ui;

import java.util.HashMap;
import java.util.Map;

/**
 * A line or two on what each packet is for and what happens when it does not arrive, shown when
 * the mouse is over it in PacketControl's lists. Keyed as PacketControl keys them: "out:" for
 * what you send, "in:" for what the server sends, then the packet's id.
 */
final class PacketNotes {

    private static final Map<String, String> NOTES = new HashMap<>();

    private PacketNotes() {}

    /** The note for a packet, or a plain line saying there is none. */
    static String of(String key) {
        return NOTES.getOrDefault(key, "No note for this one yet.");
    }

    static boolean has(String key) {
        return NOTES.containsKey(key);
    }

    static {
        String table = """
            out:accept_code_of_conduct | Says you accept the server's code of conduct while joining. Stopped: you stay on that screen.
            out:accept_teleportation | Confirms a teleport the server gave you. Stopped: the server ignores your movement and sends the teleport again every second until it is confirmed.
            out:attack | Hits an entity. Stopped: your hits do nothing, though you still see the swing.
            out:block_entity_tag_query | Asks for a block's stored data (F3+I, operators only). Stopped: no answer comes.
            out:bundle_item_selected | Which item in a bundle you have scrolled to. Stopped: the bundle hands out its default item instead.
            out:change_difficulty | Changes the difficulty from the options screen (operators). Stopped: it does not change.
            out:change_game_mode | The F3+F4 game mode switcher (operators). Stopped: your game mode stays.
            out:chat | A chat message. Stopped: nobody sees what you type.
            out:chat_ack | Tells the server which chat messages you have seen, for message signing. Stopped: after enough unseen messages the server can refuse your chat.
            out:chat_command | A command you run, such as /home. Stopped: commands do nothing.
            out:chat_command_signed | A command that carries a signed message, such as /msg or /say. Stopped: those commands do nothing.
            out:chat_session_update | Sends your chat signing key after you join. Stopped: your chat is unsigned, and servers that enforce secure chat reject it.
            out:chunk_batch_received | Tells the server you have loaded a batch of chunks and how fast to send more. Stopped: it stops sending new chunks.
            out:client_command | Respawning after death, and asking for your statistics. Stopped: you cannot respawn; the server keeps you dead.
            out:client_information | Your language, view distance, skin layers and main hand. Stopped: changes to those never reach the server.
            out:client_tick_end | Marks the end of each of your game ticks. The server uses it to tell you have stopped moving; anti-cheats use it for timing.
            out:command_suggestion | Asks for tab completions while you type a command. Stopped: the server's suggestions do not appear.
            out:configuration_acknowledged | Confirms you are leaving the world to be configured again (switching servers behind a proxy). Stopped: you stay stuck in between.
            out:container_button_click | Buttons inside screens: an enchanting option, a stonecutter recipe, a loom pattern, a lectern page. Stopped: they do nothing.
            out:container_click | Every click in an inventory or container. Stopped: items only move on your screen, and snap back when the server next sends the contents.
            out:container_close | Tells the server you closed a container. Stopped: you can walk away and the server still thinks you have the chest, or crafting grid, open.
            out:container_slot_state_changed | Switching a slot on or off in a crafter. Stopped: the slot stays as it was.
            out:cookie_response | Answers a server asking for a cookie it stored with you. Stopped: a transfer or login that waits for it hangs.
            out:custom_click_action | Clicks on buttons and text in a server's own dialogs. Stopped: they do nothing.
            out:custom_payload | Plugin and mod channel messages, and the name of your client (its brand). Stopped: mods that talk to the server stop working.
            out:custom_query_answer | Answers a plugin's question during login (proxies, modded servers). Stopped: login hangs on servers that ask.
            out:debug_subscription_request | Which debug overlays you want data for. Stopped: those overlays stay empty.
            out:edit_book | Saving or signing a book and quill. Stopped: what you wrote is lost.
            out:entity_tag_query | Asks for an entity's stored data (F3+I, operators only). Stopped: no answer comes.
            out:finish_configuration | Tells the server you are done configuring and ready for the world. Stopped: you stay on the joining screen.
            out:hello | The start of login: your name and id. Stopped: you cannot log in.
            out:intention | The first packet of every connection: the address, the game version, and whether this is a ping or a login. Stopped: no connection gets going.
            out:interact | Right click on an entity: trading, mounting, shearing, naming, feeding. Stopped: none of it happens.
            out:jigsaw_generate | The Generate button of a jigsaw block. Stopped: nothing is generated.
            out:keep_alive | Your answer to the server's keep-alive, asked every 15 seconds. Stopped: you are kicked for timing out within 30 seconds.
            out:key | Your half of setting up encryption while logging in to an online server. Stopped: login fails.
            out:lock_difficulty | The lock difficulty button. Stopped: it stays unlocked.
            out:login_acknowledged | Confirms login is done and configuration can begin. Stopped: you stay on the logging in screen.
            out:move_player_pos | Your position, when you move without turning. Stopped: the server leaves you where you were; stopped in mid-air and not falling, it kicks you for flying after 4 seconds.
            out:move_player_pos_rot | Your position and where you look, together. Stopped: the server leaves you where you were, facing the old way.
            out:move_player_rot | Where you look, when you turn without moving. Stopped: others see you facing the old way, and what you throw or shoot goes that way.
            out:move_player_status_only | Only whether you are on the ground, sent while you stand still. Stopped: the server keeps its last idea of whether you are standing or falling.
            out:move_vehicle | The position of the boat or animal you steer. Stopped: it stays where the server has it and you are pulled back to it.
            out:paddle_boat | Which paddles of your boat are moving. Stopped: others see them still.
            out:pick_item_from_block | Pick block (middle click): asks the server to put that block's item in your hand. Stopped: nothing is picked.
            out:pick_item_from_entity | Pick block on an entity. Stopped: nothing is picked.
            out:ping_request | Measures ping: the server list, and the ping chart in game. Stopped: no ping is shown.
            out:place_recipe | Clicking a recipe in the recipe book to fill the grid. Stopped: the grid stays empty.
            out:player_abilities | Tells the server you started or stopped flying, where you are allowed to. Stopped: it keeps its old idea of whether you fly.
            out:player_action | Starting, stopping and finishing digging; dropping items (Q); letting go of a bow or food; swapping hands (F). Stopped: blocks you break come back, bows never fire, nothing drops.
            out:player_command | Starting and stopping sprinting, leaving a bed, opening your elytra, a horse's jump, opening a mount's inventory. Stopped: none of those reach the server, so the elytra never opens.
            out:player_input | The movement keys you hold: directions, jump, sneak, sprint. The server takes sneaking and steering from it. Stopped: you cannot sneak or get off a mount as far as the server knows.
            out:player_loaded | Tells the server your world has finished loading after joining or respawning. Stopped: it waits out a 3 second timer before it lets you move or be hurt.
            out:pong | Your answer to a server ping. A plain server ignores it; anti-cheats time everything with it and kick when it goes missing.
            out:recipe_book_change_settings | Whether your recipe book is open and filtered. Stopped: it is forgotten next time.
            out:recipe_book_seen_recipe | Marks a new recipe as seen. Stopped: it stays highlighted next time.
            out:rename_item | The name typed in an anvil. Stopped: the item keeps its old name.
            out:resource_pack | Tells the server whether you accepted, loaded or refused its resource pack. Stopped: servers that require the pack keep waiting or kick you.
            out:seen_advancements | Which advancements tab you opened. Stopped: nothing you would notice.
            out:select_known_packs | While joining, tells the server which data packs you already have. Stopped: joining hangs.
            out:select_trade | Picking a trade in a villager's list. Stopped: the trade slots do not fill themselves.
            out:set_beacon | Confirming a beacon's effects. Stopped: the beacon does not change.
            out:set_carried_item | Which hotbar slot you hold. Stopped: the server still has you holding the old slot, so you use and hit with that item.
            out:set_command_block | Saving a command block. Stopped: it is not saved.
            out:set_command_minecart | Saving a command block minecart. Stopped: it is not saved.
            out:set_creative_mode_slot | Putting an item in a slot in creative mode. Stopped: items you take from the creative menu are not real.
            out:set_game_rule | Changing a game rule from its screen (operators). Stopped: it does not change.
            out:set_jigsaw_block | Saving a jigsaw block. Stopped: it is not saved.
            out:set_structure_block | Saving or using a structure block. Stopped: nothing happens.
            out:set_test_block | Saving a test block. Stopped: it is not saved.
            out:sign_update | The text of a sign when you finish editing it. Stopped: the sign stays blank.
            out:spectator_action | Teleporting to a player from the spectator menu. Stopped: you stay put.
            out:status_request | Asks a server for its description and player count, for the server list. Stopped: the list shows nothing for it.
            out:swing | Your arm swinging. Stopped: others do not see it; anti-cheats expect one with every hit.
            out:teleport_to_entity | A spectator teleporting to an entity. Stopped: you stay put.
            out:test_instance_block_action | Running or saving a test instance block. Stopped: nothing happens.
            out:use_item | Right click with an item in the air: eating, drinking, throwing, drawing a bow, raising a shield. Stopped: none of it happens on the server.
            out:use_item_on | Right click on a block: placing blocks, opening chests, pressing buttons, using doors. Stopped: blocks you place vanish again and nothing opens.

            in:add_entity | A new entity appearing: a mob, an item, a projectile, a player. Stopped: you never see new ones, though they can still hit you.
            in:animate | An entity's arm swing, waking up, and critical hit sparkles. Stopped: you do not see them.
            in:award_stats | Your statistics, when you open that screen. Stopped: the screen stays empty.
            in:block_changed_ack | The server confirming blocks you broke or placed. Stopped: your screen keeps its own guess, so blocks that were refused stay as ghosts.
            in:block_destruction | The cracks on a block someone else is mining. Stopped: you do not see others mining.
            in:block_entity_data | What a block holds: a sign's text, a spawner's mob, a banner's pattern, a head's skin. Stopped: those show blank or out of date.
            in:block_event | Blocks doing something: a chest lid opening, a piston moving, a note block or bell sounding. Stopped: you do not see or hear it.
            in:block_update | One block changing. Stopped: your world stops matching the server's and fills with ghost blocks.
            in:boss_event | Boss bars at the top of the screen. Stopped: they do not show or update.
            in:bundle | Several packets the server wants handled in the same tick, such as an entity and all its data. It goes by what is inside it.
            in:bundle_delimiter | Marks where such a group starts and ends on the wire. The game joins the group before this module sees it.
            in:change_difficulty | The difficulty shown in your options. Stopped: it shows the old one.
            in:chunk_batch_finished | Ends a batch of chunks; you answer it to get more. Stopped: you never answer, and the server stops sending chunks.
            in:chunk_batch_start | Begins a batch of chunks, to time how fast you load them. Stopped: the timing is off, nothing more.
            in:chunks_biomes | Biomes changed in loaded chunks (/fillbiome). Stopped: grass and water keep their old colours.
            in:clear_dialog | Closes a dialog the server opened. Stopped: it stays open.
            in:clear_titles | Clears titles from the screen. Stopped: they stay until they fade.
            in:code_of_conduct | The server's code of conduct, shown while joining. Stopped: you are never asked, and joining waits.
            in:command_suggestions | Tab completions for the command you are typing. Stopped: none appear.
            in:commands | The list of commands you may use, for completion and for marking typos red. Stopped: commands look unknown as you type them, but still run.
            in:container_close | The server closing your open container: the chest was broken, or you are too far. Stopped: the screen stays open though the server has closed it.
            in:container_set_content | Everything in the container you opened, or your whole inventory. Stopped: screens open empty or out of date.
            in:container_set_data | The numbers in a screen: a furnace's flame and arrow, enchanting costs, brewing time, an anvil's cost. Stopped: they do not move.
            in:container_set_slot | One slot changing in an open screen. Stopped: you do not see items arrive or leave.
            in:cookie_request | The server asking for a cookie it stored with you. Stopped: it gets no answer and may stop waiting for you.
            in:cooldown | Item cooldowns: ender pearls, shields, chorus fruit. Stopped: you see no cooldown, but the server still holds you to it.
            in:custom_chat_completions | Extra names the server adds to chat completion. Stopped: they are not offered.
            in:custom_payload | Plugin and mod channel messages, and the name of the server software. Stopped: mods that listen to the server hear nothing.
            in:custom_query | A plugin's question during login. Stopped: you never answer, and login hangs.
            in:custom_report_details | Extra lines the server adds to crash and disconnect reports. Stopped: they are left out.
            in:damage_event | Something was hurt: who, by what, from where. Stopped: no hurt sound, and no tilt showing where the hit came from.
            in:debug/block_value | Data for debug overlays about blocks. Stopped: those overlays stay empty.
            in:debug/chunk_value | Data for debug overlays about chunks. Stopped: those overlays stay empty.
            in:debug/entity_value | Data for debug overlays about entities. Stopped: those overlays stay empty.
            in:debug/event | Events for debug overlays. Stopped: those overlays stay empty.
            in:debug_sample | The server's tick times, for the debug chart. Stopped: the chart stays empty.
            in:delete_chat | Removes a chat message, for moderation. Stopped: deleted messages stay on your screen.
            in:disconnect | The server kicking you, with its reason. Stopped: you get no reason; the connection closes all the same.
            in:disguised_chat | Chat sent through commands such as /say, with no signature. Stopped: you do not see those messages.
            in:entity_event | An entity's moment: dying, a totem saving it, finishing eating, a villager's hearts, a firework going off. Stopped: you do not see them.
            in:entity_position_sync | An entity's exact position, sent now and then and after big moves. Stopped: entities drift from where they really are.
            in:explode | An explosion: its sound and smoke, and the push it gives you. Stopped: explosions are silent and do not throw you on your screen.
            in:finish_configuration | The server is done configuring you; the world comes next. Stopped: you stay on the joining screen.
            in:forget_level_chunk | Unloads a chunk you have left behind. Stopped: old chunks stay in view and in memory.
            in:game_event | Rain starting and stopping, your game mode changing, the ding of an arrow hitting a player, the end credits. Stopped: none of those happen on your screen.
            in:game_rule_values | The game rules, for their screen. Stopped: the screen shows nothing.
            in:game_test_highlight_pos | Marks a block for game tests. Stopped: no marker.
            in:hello | The server asking to set up encryption while you log in. Stopped: you cannot log in to an online server.
            in:hurt_animation | Which way an entity tilts when hurt. Stopped: no tilt.
            in:initialize_border | The world border when you join. Stopped: you see no border, though it is there.
            in:keep_alive | The server's keep-alive question, every 15 seconds. Stopped: you never answer and are kicked for timing out.
            in:level_chunk_with_light | A chunk: its blocks and its light. Stopped: no new terrain loads.
            in:level_event | Sounds and effects at a place: doors, a block breaking, a potion splashing, a dispenser; and the far-off ones, a wither spawning, the dragon dying, an End portal opening. Stopped: none are seen or heard.
            in:level_particles | Particles. Stopped: no particles from the server.
            in:light_update | Light changing in a chunk. Stopped: light on your screen goes stale.
            in:login | Entering a world: your entity id, game mode, dimension and view distance. Stopped: you never get in.
            in:login_compression | Switches on packet compression. Stopped: everything after it is unreadable and the connection breaks.
            in:login_disconnect | Being refused while logging in, with the reason. Stopped: you get no reason.
            in:login_finished | Login accepted, with your profile. Stopped: you stay on the logging in screen.
            in:low_disk_space_warning | A warning that the server is short of disk space. Stopped: no warning.
            in:map_item_data | What a map shows, and its markers. Stopped: maps stay blank or out of date.
            in:merchant_offers | A villager's trades. Stopped: the trading screen is empty.
            in:mount_screen_open | Opens a horse's or donkey's inventory. Stopped: it does not open.
            in:move_entity_pos | An entity moving a little. Stopped: entities stand frozen where you last saw them.
            in:move_entity_pos_rot | An entity moving and turning a little. Stopped: entities stand frozen where you last saw them.
            in:move_entity_rot | An entity turning. Stopped: entities keep facing the old way.
            in:move_minecart_along_track | A minecart's path along its rails. Stopped: minecarts move in jumps or not at all.
            in:move_vehicle | The server correcting the boat or animal you steer. Stopped: you keep your own idea of where it is.
            in:open_book | Opens a written book. Stopped: it does not open.
            in:open_screen | Opens a container's screen: a chest, a furnace, a villager. Stopped: it is open on the server, but you see nothing.
            in:open_sign_editor | Opens the sign editor. Stopped: you cannot write on the sign.
            in:ping | A ping from the server, which you answer with a pong. Anti-cheats time everything with these. Stopped: you never answer.
            in:place_ghost_recipe | The faint items a recipe book click lays in the grid. Stopped: they do not show.
            in:player_abilities | Whether you may fly, are flying, cannot be hurt, and how fast you fly and walk. Stopped: you keep the old ones on your screen, and the server disagrees.
            in:player_chat | Chat from other players. Stopped: you do not see what they say.
            in:player_combat_end | Leaving combat. The game does nothing with it.
            in:player_combat_enter | Entering combat. The game does nothing with it.
            in:player_combat_kill | You died, with the death message. Stopped: no death screen appears.
            in:player_info_remove | Players leaving the tab list. Stopped: they stay listed after they have gone.
            in:player_info_update | Players joining the tab list, and their names, skins, ping and game mode. Stopped: new players are not listed and cannot be shown in the world.
            in:player_look_at | Turns you to face a point (/tp ... facing). Stopped: you keep looking where you were.
            in:player_position | The server moving you: teleports, and being pulled back. Stopped: you stay where you are on your screen, and the server ignores your movement until you confirm.
            in:player_rotation | The server turning your view. Stopped: you keep looking where you were.
            in:pong_response | The answer to your ping request. Stopped: no ping is shown.
            in:projectile_power | How hard a fireball or wind charge is accelerating. Stopped: they fly wrongly on your screen.
            in:recipe_book_add | Recipes you have unlocked. Stopped: the recipe book does not get them.
            in:recipe_book_remove | Recipes taken away. Stopped: they stay in your book.
            in:recipe_book_settings | Whether your recipe book is open and filtered. Stopped: it starts as it was last.
            in:registry_data | While joining: the server's biomes, dimensions, enchantments and the like. Stopped: you cannot join.
            in:remove_entities | Entities that died or went out of range. Stopped: they stay on your screen as ghosts.
            in:remove_mob_effect | A potion effect ending. Stopped: it stays on your screen.
            in:reset_chat | Clears chat state when the server configures you again. Stopped: signed chat may stop working afterwards.
            in:reset_score | Removes a score from a scoreboard. Stopped: it stays shown.
            in:resource_pack_pop | Takes a server resource pack off again. Stopped: it stays on.
            in:resource_pack_push | The server offering its resource pack. Stopped: you are never asked, and servers that require it keep waiting or kick you.
            in:respawn | Respawning or changing dimension. Stopped: your screen stays in the old world.
            in:rotate_head | Which way an entity's head faces. Stopped: heads keep facing the old way.
            in:section_blocks_update | Several blocks changing at once in one part of a chunk: explosions, fills. Stopped: those changes do not show.
            in:select_advancements_tab | Which advancements tab to show. Stopped: nothing you would notice.
            in:select_known_packs | While joining, the server asking which data packs you already have. Stopped: you never answer, and joining hangs.
            in:server_data | The server's description and icon, shown in game. Stopped: they are not shown.
            in:server_links | The server's links in the pause menu. Stopped: there are none.
            in:set_action_bar_text | Text above the hotbar. Stopped: it does not show.
            in:set_border_center | The world border's centre moving. Stopped: your border stays where it was.
            in:set_border_lerp_size | The world border growing or shrinking over time. Stopped: your border stays the old size.
            in:set_border_size | The world border's size. Stopped: your border stays the old size.
            in:set_border_warning_delay | How early the world border warns you. Stopped: the old warning stays.
            in:set_border_warning_distance | How close to the world border the warning tint starts. Stopped: the old distance stays.
            in:set_camera | Makes you see through another entity's eyes (spectating). Stopped: you keep your own view.
            in:set_chunk_cache_center | Which chunk your loaded area is centred on. Stopped: chunks far from the old centre are thrown away as they arrive.
            in:set_chunk_cache_radius | The server's view distance. Stopped: you keep the old one.
            in:set_cursor_item | The item on your cursor in an inventory. Stopped: the cursor shows your own guess.
            in:set_default_spawn_position | The world spawn point, which compasses point to. Stopped: your compass keeps pointing at the old one.
            in:set_display_objective | Which scoreboard shows where: the sidebar, the tab list, under names. Stopped: scoreboards do not appear or change.
            in:set_entity_data | What an entity is like right now: health, pose, burning, invisible, sneaking, its name, the item in a frame. Stopped: entities keep how they first looked.
            in:set_entity_link | A lead between two entities. Stopped: leads are not drawn.
            in:set_entity_motion | An entity's velocity; for you, that is knockback. Stopped: hits do not push you on your screen, which anti-cheats notice.
            in:set_equipment | The armour and held items of others. Stopped: you see them with what they first had.
            in:set_experience | Your experience bar and level. Stopped: it does not move.
            in:set_health | Your health, hunger and saturation. Stopped: the bars stand still, and you do not see yourself die.
            in:set_held_slot | The server changing which hotbar slot you hold. Stopped: you keep your own.
            in:set_objective | A scoreboard objective being made, changed or removed. Stopped: scoreboards do not appear or change.
            in:set_passengers | Who is riding what. Stopped: riders are shown standing beside their mounts.
            in:set_player_inventory | One slot of your inventory changing while no screen is open. Stopped: your hotbar goes out of date.
            in:set_player_team | Teams: name colours, prefixes, whether you can push each other, whose name tags show. Stopped: names show plain.
            in:set_score | A score changing. Stopped: scoreboards show old numbers.
            in:set_simulation_distance | The server's simulation distance. Stopped: you keep the old one.
            in:set_subtitle_text | The small line under a title. Stopped: it does not show.
            in:set_time | The world's age and time of day. Stopped: your sun and moon stop matching the server's.
            in:set_title_text | A title across the screen. Stopped: it does not show.
            in:set_titles_animation | How long titles fade in, stay and fade out. Stopped: they use the old timing.
            in:show_dialog | Opens a dialog the server made. Stopped: it does not open.
            in:sound | A sound at a place. Stopped: you do not hear it.
            in:sound_entity | A sound that follows an entity. Stopped: you do not hear it.
            in:start_configuration | The server sending you back to be configured again (switching servers behind a proxy). PacketControl always lets this one through in a world, since everything held must go first.
            in:status_response | A server's answer for the server list: description, players, version. Stopped: the list shows nothing for it.
            in:stop_sound | Stops a sound. Stopped: it plays on.
            in:store_cookie | The server giving you a cookie to keep for it. Stopped: you have nothing to give back when it asks.
            in:system_chat | Messages from the server: command output, joins and leaves, deaths. Stopped: you see none of them.
            in:tab_list | The header and footer of the tab list. Stopped: they do not show or change.
            in:tag_query | The answer to asking for an entity's or block's data (F3+I). Stopped: nothing is shown.
            in:take_item_entity | An item flying to whoever picked it up. Stopped: picked up items just vanish.
            in:teleport_entity | An entity moving far at once. Stopped: it stays where you last saw it.
            in:test_instance_block_status | The state of a test instance block. Stopped: its screen shows nothing.
            in:ticking_state | The server's tick rate, and whether it is frozen (/tick). Stopped: your game keeps animating at the old rate.
            in:ticking_step | The server stepping a few ticks while frozen. Stopped: your game does not follow.
            in:transfer | The server sending you on to another server. Stopped: you are not moved, and this server drops you.
            in:update_advancements | Advancements you earned, and their progress. Stopped: no toasts, and the screen is out of date.
            in:update_attributes | An entity's numbers: max health, speed, reach, size. Stopped: yours go stale, so you move at the old speed and the server disagrees.
            in:update_enabled_features | Which experimental features the server has on. Stopped: joining may fail on blocks and items you do not expect.
            in:update_mob_effect | A potion effect starting on an entity. Stopped: you do not get speed, jump boost and the like on your screen, and the server disagrees with how you move.
            in:update_recipes | The recipes the server has. Stopped: the recipe book and stonecutter have nothing to show.
            in:update_tags | Which blocks and items belong to which groups (what a pickaxe mines, what burns). Stopped: tools and mining behave wrongly on your screen.
            in:waypoint | Markers on the locator bar. Stopped: the bar shows none.
            """;
        for (String line : table.split("\n")) {
            int bar = line.indexOf(" | ");
            if (bar > 0) NOTES.put(line.substring(0, bar).trim(), line.substring(bar + 3).trim());
        }
    }
}
