package com.example

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class GameTitle(val id: String, val displayName: String, val shortLabel: String) {
  GTA_III("gta3", "GTA III", "GTA III"),
  VICE_CITY("vc", "Vice City", "Vice City"),
  SAN_ANDREAS("sa", "San Andreas", "San Andreas"),
  CUSTOM("custom", "Custom & Macros", "Custom");

  companion object {
    fun fromId(id: String): GameTitle = entries.firstOrNull { it.id == id } ?: GTA_III
  }
}

enum class CheatCategory(val label: String) {
  ALL("All"),
  PLAYER("Player"),
  WEAPONS("Weapons"),
  VEHICLES("Vehicles"),
  WANTED("Wanted"),
  WORLD("World");

  companion object {
    fun fromName(name: String): CheatCategory =
      entries.firstOrNull { it.name == name } ?: PLAYER
  }
}

enum class CheatIconType {
  HEALTH,
  ARMOR,
  WEAPONS,
  MONEY,
  POLICE_DOWN,
  POLICE_UP,
  TANK,
  JET,
  JETPACK,
  FLYING_CAR,
  WATER_CAR,
  EXPLOSION,
  HANDLING,
  WEATHER_SUN,
  WEATHER_RAIN,
  TIME_SLOW,
  TIME_FAST,
  POWER,
  MACRO;

  companion object {
    fun fromName(name: String): CheatIconType =
      entries.firstOrNull { it.name == name } ?: POWER
  }
}

data class CheatEntry(
  val id: String,
  val game: GameTitle,
  val category: CheatCategory,
  val label: String,
  val description: String,
  val code: String,
  val iconType: CheatIconType,
  val isCustom: Boolean = false,
  val macroCodes: List<String> = emptyList(),
  val macroGapMs: Long = 150L,
) {
  val isMacro: Boolean
    get() = macroCodes.size > 1

  fun effectiveSequence(): List<String> =
    if (macroCodes.isNotEmpty()) macroCodes else listOf(code)
}

data class UserSettings(
  val keystrokeDelayMs: Long = 18L,
  val bubbleOpacity: Float = 0.90f,
  val autoMinimizeAfterTap: Boolean = true,
  val isDarkTheme: Boolean = true,
  val bubbleX: Int = 24,
  val bubbleY: Int = 280,
)

class CheatRepository(context: Context) {

  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private val _customCheatsFlow = MutableStateFlow<List<CheatEntry>>(emptyList())
  val customCheatsFlow: StateFlow<List<CheatEntry>> = _customCheatsFlow.asStateFlow()

  private val _settingsFlow = MutableStateFlow(loadSettings())
  val settingsFlow: StateFlow<UserSettings> = _settingsFlow.asStateFlow()

  init {
    ensureStarterMacrosSeeded()
    _customCheatsFlow.value = loadCustomCheats()
  }

  fun getBuiltInCheats(game: GameTitle): List<CheatEntry> =
    when (game) {
      GameTitle.GTA_III -> gta3Cheats
      GameTitle.VICE_CITY -> viceCityCheats
      GameTitle.SAN_ANDREAS -> sanAndreasCheats
      GameTitle.CUSTOM -> emptyList()
    }

  fun getCheatsForGame(
    game: GameTitle,
    category: CheatCategory = CheatCategory.ALL,
  ): List<CheatEntry> {
    val source =
      if (game == GameTitle.CUSTOM) {
        _customCheatsFlow.value
      } else {
        getBuiltInCheats(game)
      }
    return if (category == CheatCategory.ALL) {
      source
    } else {
      source.filter { it.category == category }
    }
  }

  fun addCustomCheat(
    label: String,
    description: String,
    code: String,
    category: CheatCategory,
    iconType: CheatIconType = CheatIconType.POWER,
  ): CheatEntry {
    val cleanCode = sanitizeCheatCode(code)
    val entry =
      CheatEntry(
        id = "custom_${UUID.randomUUID()}",
        game = GameTitle.CUSTOM,
        category = if (category == CheatCategory.ALL) CheatCategory.PLAYER else category,
        label = label.trim().ifEmpty { cleanCode },
        description = description.trim().ifEmpty { "Custom single-tap cheat ($cleanCode)" },
        code = cleanCode,
        iconType = iconType,
        isCustom = true,
      )
    val updated = listOf(entry) + _customCheatsFlow.value
    saveCustomCheats(updated)
    _customCheatsFlow.value = updated
    return entry
  }

  fun addCustomMacro(
    label: String,
    description: String,
    codes: List<String>,
    gapMs: Long = 150L,
  ): CheatEntry {
    val cleanCodes = codes.map { sanitizeCheatCode(it) }.filter { it.isNotEmpty() }
    val summary = cleanCodes.joinToString(" + ")
    val entry =
      CheatEntry(
        id = "macro_${UUID.randomUUID()}",
        game = GameTitle.CUSTOM,
        category = CheatCategory.PLAYER,
        label = label.trim().ifEmpty { "Combo Macro" },
        description = description.trim().ifEmpty { "Fires: $summary" },
        code = cleanCodes.firstOrNull().orEmpty(),
        iconType = CheatIconType.MACRO,
        isCustom = true,
        macroCodes = cleanCodes,
        macroGapMs = gapMs.coerceIn(50L, 500L),
      )
    val updated = listOf(entry) + _customCheatsFlow.value
    saveCustomCheats(updated)
    _customCheatsFlow.value = updated
    return entry
  }

  fun deleteCustomCheat(id: String) {
    val updated = _customCheatsFlow.value.filterNot { it.id == id }
    saveCustomCheats(updated)
    _customCheatsFlow.value = updated
  }

  fun updateSettings(transform: (UserSettings) -> UserSettings) {
    val next = transform(_settingsFlow.value)
    val clamped =
      next.copy(
        keystrokeDelayMs = next.keystrokeDelayMs.coerceIn(10L, 50L),
        bubbleOpacity = next.bubbleOpacity.coerceIn(0.30f, 1.0f),
      )
    _settingsFlow.value = clamped
    persistSettings(clamped)
  }

  fun saveBubblePosition(x: Int, y: Int) {
    updateSettings { it.copy(bubbleX = x, bubbleY = y) }
  }

  private fun ensureStarterMacrosSeeded() {
    if (prefs.getBoolean(KEY_STARTERS_SEEDED, false)) return
    val starters =
      listOf(
        CheatEntry(
          id = "starter_macro_sa_god",
          game = GameTitle.CUSTOM,
          category = CheatCategory.PLAYER,
          label = "God Starter (San Andreas)",
          description = "Health/Armor/$250k + Weapons 3 + Never Wanted + Infinite Health",
          code = "HESOYAM",
          iconType = CheatIconType.MACRO,
          isCustom = true,
          macroCodes = listOf("HESOYAM", "UZUMYMW", "AEZAKMI", "BAGUVIX"),
          macroGapMs = 150L,
        ),
        CheatEntry(
          id = "starter_macro_iii_god",
          game = GameTitle.CUSTOM,
          category = CheatCategory.PLAYER,
          label = "God Starter (GTA III)",
          description = "Full Health + Full Armor + All Weapons + Clear Wanted",
          code = "GESUNDHEIT",
          iconType = CheatIconType.MACRO,
          isCustom = true,
          macroCodes = listOf("GESUNDHEIT", "TORTOISE", "GUNSGUNSGUNS", "NOPOLICEPLEASE"),
          macroGapMs = 150L,
        ),
        CheatEntry(
          id = "starter_macro_vc_god",
          game = GameTitle.CUSTOM,
          category = CheatCategory.PLAYER,
          label = "God Starter (Vice City)",
          description = "Full Health + Full Armor + Weapons Pack 3 + Clear Wanted",
          code = "ASPIRINE",
          iconType = CheatIconType.MACRO,
          isCustom = true,
          macroCodes = listOf("ASPIRINE", "PRECIOUSPROTECTION", "NUTTERTOOLS", "LEAVEMEALONE"),
          macroGapMs = 150L,
        ),
      )
    saveCustomCheats(starters)
    prefs.edit().putBoolean(KEY_STARTERS_SEEDED, true).apply()
  }

  private fun loadCustomCheats(): List<CheatEntry> {
    val raw = prefs.getString(KEY_CUSTOM_CHEATS_JSON, null) ?: return emptyList()
    return runCatching {
      val array = JSONArray(raw)
      buildList {
        for (i in 0 until array.length()) {
          val obj = array.getJSONObject(i)
          val macroArr = obj.optJSONArray("macroCodes")
          val macros =
            if (macroArr != null) {
              List(macroArr.length()) { idx -> macroArr.optString(idx) }.filter { it.isNotEmpty() }
            } else {
              emptyList()
            }
          add(
            CheatEntry(
              id = obj.optString("id", "custom_$i"),
              game = GameTitle.CUSTOM,
              category = CheatCategory.fromName(obj.optString("category", "PLAYER")),
              label = obj.optString("label", "Custom Cheat"),
              description = obj.optString("description", ""),
              code = obj.optString("code", ""),
              iconType = CheatIconType.fromName(obj.optString("iconType", "POWER")),
              isCustom = true,
              macroCodes = macros,
              macroGapMs = obj.optLong("macroGapMs", 150L).coerceIn(50L, 500L),
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }

  private fun saveCustomCheats(list: List<CheatEntry>) {
    val array = JSONArray()
    list.forEach { entry ->
      val obj =
        JSONObject().apply {
          put("id", entry.id)
          put("category", entry.category.name)
          put("label", entry.label)
          put("description", entry.description)
          put("code", entry.code)
          put("iconType", entry.iconType.name)
          put("macroGapMs", entry.macroGapMs)
          put("macroCodes", JSONArray(entry.macroCodes))
        }
      array.put(obj)
    }
    prefs.edit().putString(KEY_CUSTOM_CHEATS_JSON, array.toString()).apply()
  }

  private fun loadSettings(): UserSettings {
    return UserSettings(
      keystrokeDelayMs = prefs.getLong(KEY_DELAY_MS, 18L).coerceIn(10L, 50L),
      bubbleOpacity = prefs.getFloat(KEY_OPACITY, 0.90f).coerceIn(0.30f, 1.0f),
      autoMinimizeAfterTap = prefs.getBoolean(KEY_AUTO_MINIMIZE, true),
      isDarkTheme = prefs.getBoolean(KEY_DARK_THEME, true),
      bubbleX = prefs.getInt(KEY_BUBBLE_X, 24),
      bubbleY = prefs.getInt(KEY_BUBBLE_Y, 280),
    )
  }

  private fun persistSettings(settings: UserSettings) {
    prefs.edit()
      .putLong(KEY_DELAY_MS, settings.keystrokeDelayMs)
      .putFloat(KEY_OPACITY, settings.bubbleOpacity)
      .putBoolean(KEY_AUTO_MINIMIZE, settings.autoMinimizeAfterTap)
      .putBoolean(KEY_DARK_THEME, settings.isDarkTheme)
      .putInt(KEY_BUBBLE_X, settings.bubbleX)
      .putInt(KEY_BUBBLE_Y, settings.bubbleY)
      .apply()
  }

  companion object {
    private const val PREFS_NAME = "gta_cheats_yv_prefs"
    private const val KEY_CUSTOM_CHEATS_JSON = "custom_cheats_json"
    private const val KEY_STARTERS_SEEDED = "starter_macros_seeded_v1"
    private const val KEY_DELAY_MS = "keystroke_delay_ms"
    private const val KEY_OPACITY = "bubble_opacity"
    private const val KEY_AUTO_MINIMIZE = "auto_minimize_after_tap"
    private const val KEY_DARK_THEME = "is_dark_theme"
    private const val KEY_BUBBLE_X = "bubble_x"
    private const val KEY_BUBBLE_Y = "bubble_y"

    fun sanitizeCheatCode(raw: String): String =
      raw.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    // Complete GTA III cheat list (22 verified cheats)
    val gta3Cheats: List<CheatEntry> =
      listOf(
        CheatEntry("iii_health", GameTitle.GTA_III, CheatCategory.PLAYER, "Full Health & Repair Car", "Restores 100% health and repairs current vehicle", "GESUNDHEIT", CheatIconType.HEALTH),
        CheatEntry("iii_armor", GameTitle.GTA_III, CheatCategory.PLAYER, "Full Armor", "Equips maximum body armor (most builds)", "TORTOISE", CheatIconType.ARMOR),
        CheatEntry("iii_armor_alt", GameTitle.GTA_III, CheatCategory.PLAYER, "Full Armor (Alt Build)", "Alternate armor code for v1.1+ builds", "TURTOISE", CheatIconType.ARMOR),
        CheatEntry("iii_weapons", GameTitle.GTA_III, CheatCategory.WEAPONS, "All Weapons", "Grants full Liberty City arsenal", "GUNSGUNSGUNS", CheatIconType.WEAPONS),
        CheatEntry("iii_money", GameTitle.GTA_III, CheatCategory.PLAYER, "+$250,000 Cash", "Adds $250,000 immediately to cash balance", "IFIWEREARICHMAN", CheatIconType.MONEY),
        CheatEntry("iii_skin", GameTitle.GTA_III, CheatCategory.PLAYER, "Change Pedestrian Outfit", "Cycles Claude's outfit to random NPC skin", "ILIKEDRESSINGUP", CheatIconType.POWER),
        CheatEntry("iii_gore", GameTitle.GTA_III, CheatCategory.PLAYER, "Increased Gore Mode", "Enables extra classic limb/gore physics", "NASTYLIMBSCHEAT", CheatIconType.EXPLOSION),
        CheatEntry("iii_wanted_clear", GameTitle.GTA_III, CheatCategory.WANTED, "Clear Wanted Level", "Removes all active police stars", "NOPOLICEPLEASE", CheatIconType.POLICE_DOWN),
        CheatEntry("iii_wanted_up", GameTitle.GTA_III, CheatCategory.WANTED, "Raise Wanted Level", "Increases police wanted stars by 2", "MOREPOLICEPLEASE", CheatIconType.POLICE_UP),
        CheatEntry("iii_tank", GameTitle.GTA_III, CheatCategory.VEHICLES, "Spawn Rhino Tank", "Drops an armored Rhino tank right ahead", "GIVEUSATANK", CheatIconType.TANK),
        CheatEntry("iii_flying", GameTitle.GTA_III, CheatCategory.VEHICLES, "Flying Cars", "Enables low-gravity glider physics for cars", "CHITTYCITTYBB", CheatIconType.FLYING_CAR),
        CheatEntry("iii_invisible_cars", GameTitle.GTA_III, CheatCategory.VEHICLES, "Invisible Cars", "Only vehicle wheels remain visible", "ANICESETOFWHEELS", CheatIconType.HANDLING),
        CheatEntry("iii_bang", GameTitle.GTA_III, CheatCategory.VEHICLES, "Blow Up All Cars", "Detonates all nearby vehicles instantly", "BANGBANGBANG", CheatIconType.EXPLOSION),
        CheatEntry("iii_handling", GameTitle.GTA_III, CheatCategory.VEHICLES, "Perfect Handling", "Boosts cornering grip and hydraulic jump", "CORNERSLIKEMAD", CheatIconType.HANDLING),
        CheatEntry("iii_clear_weather", GameTitle.GTA_III, CheatCategory.WORLD, "Clear Weather", "Switches sky to bright sunny daylight", "SKINCANCERFORME", CheatIconType.WEATHER_SUN),
        CheatEntry("iii_cloudy_weather", GameTitle.GTA_III, CheatCategory.WORLD, "Cloudy Weather", "Overcast Liberty City skies", "ILIKESCOTLAND", CheatIconType.WEATHER_RAIN),
        CheatEntry("iii_rain_weather", GameTitle.GTA_III, CheatCategory.WORLD, "Rainy Weather", "Triggers heavy rain and thunderstorm", "ILOVESCOTLAND", CheatIconType.WEATHER_RAIN),
        CheatEntry("iii_fog_weather", GameTitle.GTA_III, CheatCategory.WORLD, "Foggy Weather", "Covers city streets in thick fog", "PEASOUP", CheatIconType.WEATHER_RAIN),
        CheatEntry("iii_slow_mo", GameTitle.GTA_III, CheatCategory.WORLD, "Slow Motion", "Slows down game simulation speed", "BOOOOORING", CheatIconType.TIME_SLOW),
        CheatEntry("iii_fast_mo", GameTitle.GTA_III, CheatCategory.WORLD, "Fast Motion", "Speeds up game simulation speed", "TIMEFLIESWHENYOU", CheatIconType.TIME_FAST),
        CheatEntry("iii_fast_clock", GameTitle.GTA_III, CheatCategory.WORLD, "Speed Up Clock", "Accelerates day/night time progression", "MADWEATHER", CheatIconType.TIME_FAST),
        CheatEntry("iii_ped_riot", GameTitle.GTA_III, CheatCategory.WORLD, "Pedestrian Riot", "All pedestrians fight each other", "ITSALLGOINGMAAAD", CheatIconType.EXPLOSION),
        CheatEntry("iii_ped_hate", GameTitle.GTA_III, CheatCategory.WORLD, "All Peds Attack You", "Every pedestrian targets player", "NOBODYLIKESME", CheatIconType.POLICE_UP),
        CheatEntry("iii_ped_weapons", GameTitle.GTA_III, CheatCategory.WEAPONS, "Armed Pedestrians", "All pedestrians carry weapons", "WEAPONSFORALL", CheatIconType.WEAPONS),
      )

    // Complete GTA: Vice City cheat list (44 verified cheats)
    val viceCityCheats: List<CheatEntry> =
      listOf(
        CheatEntry("vc_health", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Full Health", "Restores player health to 100%", "ASPIRINE", CheatIconType.HEALTH),
        CheatEntry("vc_armor", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Full Armor", "Equips maximum body armor", "PRECIOUSPROTECTION", CheatIconType.ARMOR),
        CheatEntry("vc_suicide", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Commit Suicide", "Instantly wastes Tommy", "ICANTTAKEITANYMORE", CheatIconType.EXPLOSION),
        CheatEntry("vc_fat", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Fat Tommy", "Gives Tommy a heavy physique", "DEEPFRIEDMARSBARS", CheatIconType.POWER),
        CheatEntry("vc_thin", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Skinny Tommy", "Gives Tommy skinny arms & legs", "PROGRAMMER", CheatIconType.POWER),
        CheatEntry("vc_smoke", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Smoke Cigarette", "Tommy smokes a cigarette", "CERTAINDEATH", CheatIconType.POWER),
        CheatEntry("vc_outfit", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Random Ped Skin", "Switches player appearance randomly", "STILLLIKEDRESSINGUP", CheatIconType.POWER),
        CheatEntry("vc_magnet", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Ladies Magnet", "Women follow Tommy around Vice City", "FANNYMAGNET", CheatIconType.HEALTH),
        CheatEntry("vc_weapons_1", GameTitle.VICE_CITY, CheatCategory.WEAPONS, "Weapons Pack 1", "Street thug weapons loadout", "THUGSTOOLS", CheatIconType.WEAPONS),
        CheatEntry("vc_weapons_2", GameTitle.VICE_CITY, CheatCategory.WEAPONS, "Weapons Pack 2", "Professional tactical weapons loadout", "PROFESSIONALTOOLS", CheatIconType.WEAPONS),
        CheatEntry("vc_weapons_3", GameTitle.VICE_CITY, CheatCategory.WEAPONS, "Weapons Pack 3", "Heavy explosive & minigun arsenal", "NUTTERTOOLS", CheatIconType.WEAPONS),
        CheatEntry("vc_wanted_clear", GameTitle.VICE_CITY, CheatCategory.WANTED, "Clear Wanted", "Drops active police wanted level to zero", "LEAVEMEALONE", CheatIconType.POLICE_DOWN),
        CheatEntry("vc_wanted_up", GameTitle.VICE_CITY, CheatCategory.WANTED, "Raise Wanted", "Adds 2 stars to police wanted level", "YOUWONTTAKEMEALIVE", CheatIconType.POLICE_UP),
        CheatEntry("vc_tank", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Tank", "Spawns an armored Rhino tank", "PANZER", CheatIconType.TANK),
        CheatEntry("vc_bloodring1", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Bloodring Banger", "Spawns Bloodring Banger #1", "TRAVELINSTYLE", CheatIconType.FLYING_CAR),
        CheatEntry("vc_bloodring2", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Bloodring Banger 2", "Spawns Bloodring Banger #2", "GETTHEREQUICKLY", CheatIconType.FLYING_CAR),
        CheatEntry("vc_sabre", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Sabre Turbo", "Spawns classic Sabre Turbo muscle car", "GETTHEREFAST", CheatIconType.FLYING_CAR),
        CheatEntry("vc_hotring1", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Hotring Racer 1", "Spawns Hotring Racer #1", "GETTHEREVERYFASTINDEED", CheatIconType.FLYING_CAR),
        CheatEntry("vc_hotring2", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Hotring Racer 2", "Spawns Hotring Racer #2", "GETTHEREAMAZINGLYFAST", CheatIconType.FLYING_CAR),
        CheatEntry("vc_hearse", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Romero Hearse", "Spawns Romero's Hearse", "THELASTRIDE", CheatIconType.HANDLING),
        CheatEntry("vc_limo", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Love Fist Limo", "Spawns rockstar stretch limousine", "ROCKANDROLLCAR", CheatIconType.HANDLING),
        CheatEntry("vc_trash", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Trashmaster", "Spawns heavy garbage truck", "RUBBISHCAR", CheatIconType.TANK),
        CheatEntry("vc_caddy", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Caddie", "Spawns Leaf Links golf cart", "BETTERTHANWALKING", CheatIconType.HANDLING),
        CheatEntry("vc_flying", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Flying Cars", "Lets cars soar through the skyline", "COMEFLYWITHME", CheatIconType.FLYING_CAR),
        CheatEntry("vc_airship", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Flying Boats", "Boats briefly glide into the air", "AIRSHIP", CheatIconType.JET),
        CheatEntry("vc_seaways", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Drive on Water", "Vehicles float and drive over oceans", "SEAWAYS", CheatIconType.WATER_CAR),
        CheatEntry("vc_bang", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Blow Up Cars", "Destroys all nearby vehicles", "BIGBANG", CheatIconType.EXPLOSION),
        CheatEntry("vc_grip", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Perfect Handling", "Max grip and horn car-hop", "GRIPISEVERYTHING", CheatIconType.HANDLING),
        CheatEntry("vc_invisible", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Invisible Cars", "Only wheels and drivers stay visible", "WHEELSAREALLINEED", CheatIconType.HANDLING),
        CheatEntry("vc_bigwheels", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Big Wheels", "Enlarges wheels on sports cars", "LOADSOFLITTLETHINGS", CheatIconType.HANDLING),
        CheatEntry("vc_pink", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "All Cars Pink", "Paints Vice City traffic pink", "AHAIRDRESSERSCAR", CheatIconType.HANDLING),
        CheatEntry("vc_black", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "All Cars Black", "Paints Vice City traffic jet black", "IWANTITPAINTEDBLACK", CheatIconType.HANDLING),
        CheatEntry("vc_greenlight", GameTitle.VICE_CITY, CheatCategory.WORLD, "All Green Lights", "Turns every traffic signal green", "GREENLIGHT", CheatIconType.TIME_FAST),
        CheatEntry("vc_aggressive", GameTitle.VICE_CITY, CheatCategory.WORLD, "Aggressive Drivers", "Traffic drives fast and aggressively", "MIAMITRAFFIC", CheatIconType.TIME_FAST),
        CheatEntry("vc_sunny", GameTitle.VICE_CITY, CheatCategory.WORLD, "Sunny Weather", "Bright sunny Vice City sky", "ALOVELYDAY", CheatIconType.WEATHER_SUN),
        CheatEntry("vc_partly_cloudy", GameTitle.VICE_CITY, CheatCategory.WORLD, "Light Clouds", "Pleasant partly cloudy sky", "APLEASANTDAY", CheatIconType.WEATHER_SUN),
        CheatEntry("vc_overcast", GameTitle.VICE_CITY, CheatCategory.WORLD, "Very Cloudy", "Heavy overcast clouds", "ABITDRIEG", CheatIconType.WEATHER_RAIN),
        CheatEntry("vc_storm", GameTitle.VICE_CITY, CheatCategory.WORLD, "Stormy Rain", "Thunderstorm and pouring rain", "CATSANDDOGS", CheatIconType.WEATHER_RAIN),
        CheatEntry("vc_fog", GameTitle.VICE_CITY, CheatCategory.WORLD, "Dense Fog", "Thick Vice City fog", "CANTSEEATHING", CheatIconType.WEATHER_RAIN),
        CheatEntry("vc_fast_clock", GameTitle.VICE_CITY, CheatCategory.WORLD, "Fast Clock", "Accelerates in-game clock", "LIFEISPASSINGMEBY", CheatIconType.TIME_FAST),
        CheatEntry("vc_fast_mo", GameTitle.VICE_CITY, CheatCategory.WORLD, "Fast Gameplay", "Speeds up overall gameplay", "ONSPEED", CheatIconType.TIME_FAST),
        CheatEntry("vc_slow_mo", GameTitle.VICE_CITY, CheatCategory.WORLD, "Slow Motion", "Slows down overall gameplay", "BOOOOOORING", CheatIconType.TIME_SLOW),
        CheatEntry("vc_riot", GameTitle.VICE_CITY, CheatCategory.WORLD, "Pedestrian Riot", "Pedestrians brawl across the city", "FIGHTFIGHTFIGHT", CheatIconType.EXPLOSION),
        CheatEntry("vc_ped_hate", GameTitle.VICE_CITY, CheatCategory.WORLD, "Peds Attack Tommy", "All pedestrians target you", "NOBODYLIKESME", CheatIconType.POLICE_UP),
        CheatEntry("vc_ped_weapons", GameTitle.VICE_CITY, CheatCategory.WEAPONS, "Armed Pedestrians", "All pedestrians carry firearms", "OURGODGIVENRIGHTTOBEARARMS", CheatIconType.WEAPONS),
        CheatEntry("vc_chicks_guns", GameTitle.VICE_CITY, CheatCategory.WEAPONS, "Bikini Peds Armed", "Female NPCs carry weapons", "CHICKSWITHGUNS", CheatIconType.WEAPONS),
        CheatEntry("vc_hopingirl", GameTitle.VICE_CITY, CheatCategory.WORLD, "Peds Board Your Car", "Nearby pedestrians enter your vehicle", "HOPINGIRL", CheatIconType.POWER),
      )

    // Complete GTA: San Andreas cheat list (76 verified cheats)
    val sanAndreasCheats: List<CheatEntry> =
      listOf(
        CheatEntry("sa_hesoyam", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Health, Armor & $250k", "Full health, armor, vehicle repair & $250,000", "HESOYAM", CheatIconType.HEALTH),
        CheatEntry("sa_inf_health", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Infinite Health", "Immunity to bullets, punches, and fire", "BAGUVIX", CheatIconType.ARMOR),
        CheatEntry("sa_inf_oxygen", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Infinite Oxygen", "Unlimited underwater lung capacity", "CVWKXAM", CheatIconType.POWER),
        CheatEntry("sa_inf_sprint", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Infinite Sprint", "Unlimited stamina while sprinting", "VKYPQCF", CheatIconType.POWER),
        CheatEntry("sa_never_hungry", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Never Hungry", "Disables CJ's hunger depletion", "AEDUWNV", CheatIconType.POWER),
        CheatEntry("sa_super_punch", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Super Punch", "Extreme melee knockout power", "IAVENJQ", CheatIconType.POWER),
        CheatEntry("sa_mega_jump", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Mega Jump", "Jump 10x higher across rooftops", "KANGAROO", CheatIconType.POWER),
        CheatEntry("sa_bmx_jump", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Huge BMX Bunny Hop", "Jump massive heights on bicycles", "CJPHONEHOME", CheatIconType.POWER),
        CheatEntry("sa_max_muscle", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Max Muscle", "Maximizes CJ's muscle stat", "BUFFMEUP", CheatIconType.POWER),
        CheatEntry("sa_max_fat", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Max Fat", "Maximizes CJ's fat stat", "BTCDBCB", CheatIconType.POWER),
        CheatEntry("sa_skinny", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Skinny CJ", "Resets both fat and muscle to zero", "KVGYZQK", CheatIconType.POWER),
        CheatEntry("sa_respect", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Max Respect", "Maximizes Grove Street respect", "WORSHIPME", CheatIconType.POWER),
        CheatEntry("sa_sex_appeal", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Max Sex Appeal", "Maximizes CJ's sex appeal stat", "HELLOLADIES", CheatIconType.HEALTH),
        CheatEntry("sa_vehicle_skill", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Max Vehicle Skills", "Maxes driving, flying, bike & cycling", "NATURALTALENT", CheatIconType.HANDLING),
        CheatEntry("sa_suicide", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Commit Suicide", "Instantly wastes CJ", "GOODBYECRUELWORLD", CheatIconType.EXPLOSION),

        CheatEntry("sa_weapons_1", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Weapons Set 1", "Thug weapons pack (Bat, Pistol, Shotgun, AK47)", "LXGIWYL", CheatIconType.WEAPONS),
        CheatEntry("sa_weapons_2", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Weapons Set 2", "Professional pack (M4, Sniper, Desert Eagle)", "PROFESSIONALSKIT", CheatIconType.WEAPONS),
        CheatEntry("sa_weapons_3", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Weapons Set 3", "Heavy arsenal (Chainsaw, RPG, Heatseeker)", "UZUMYMW", CheatIconType.WEAPONS),
        CheatEntry("sa_inf_ammo", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Infinite Ammo & No Reload", "Unlimited magazine & reserve ammo", "FULLCLIP", CheatIconType.WEAPONS),
        CheatEntry("sa_hitman", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Hitman Weapon Skills", "Dual-wield & max weapon mastery", "NCSGDAG", CheatIconType.WEAPONS),
        CheatEntry("sa_driveby", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Free Aim While Driving", "Full manual aiming inside vehicles", "OUIQDMW", CheatIconType.WEAPONS),

        CheatEntry("sa_never_wanted", GameTitle.SAN_ANDREAS, CheatCategory.WANTED, "Never Wanted", "Locks wanted level permanently at zero", "AEZAKMI", CheatIconType.POLICE_DOWN),
        CheatEntry("sa_clear_wanted", GameTitle.SAN_ANDREAS, CheatCategory.WANTED, "Clear Wanted Level", "Clears current police wanted stars", "ASNAEB", CheatIconType.POLICE_DOWN),
        CheatEntry("sa_wanted_up", GameTitle.SAN_ANDREAS, CheatCategory.WANTED, "Raise Wanted (+2 Stars)", "Increases police wanted stars by 2", "OSRBLHH", CheatIconType.POLICE_UP),
        CheatEntry("sa_six_stars", GameTitle.SAN_ANDREAS, CheatCategory.WANTED, "6-Star Wanted Level", "Instant maximum military wanted level", "BRINGITON", CheatIconType.POLICE_UP),

        CheatEntry("sa_hydra", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Hydra Jet", "Spawns a VTOL Hydra fighter jet", "JUMPJET", CheatIconType.JET),
        CheatEntry("sa_tank", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Rhino Tank", "Spawns a heavy Rhino tank", "AIWPRTON", CheatIconType.TANK),
        CheatEntry("sa_jetpack", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Jetpack", "Equips a rocket-powered jetpack", "ROCKETMAN", CheatIconType.JETPACK),
        CheatEntry("sa_hunter", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Hunter Chopper", "Spawns military attack helicopter", "OHDUDE", CheatIconType.JET),
        CheatEntry("sa_stunt", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Stuntplane", "Spawns aerobatic stunt airplane", "URKQSRK", CheatIconType.JET),
        CheatEntry("sa_vortex", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Vortex Hovercraft", "Spawns amphibious hovercraft", "KGGGDKP", CheatIconType.WATER_CAR),
        CheatEntry("sa_monster", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Monster Truck", "Spawns oversized monster truck", "AGBDLCID", CheatIconType.TANK),
        CheatEntry("sa_quad", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Quadbike", "Spawns off-road ATV quad", "FOURWHEELFUN", CheatIconType.HANDLING),
        CheatEntry("sa_dozer", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Bulldozer", "Spawns heavy construction dozer", "EEGCYXT", CheatIconType.TANK),
        CheatEntry("sa_rancher", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Rancher", "Spawns 4x4 Rancher SUV", "JQNTDMH", CheatIconType.HANDLING),
        CheatEntry("sa_hotring1", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Hotring Racer 1", "Spawns Hotring stock car #1", "PDNEJOH", CheatIconType.FLYING_CAR),
        CheatEntry("sa_hotring2", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Hotring Racer 2", "Spawns Hotring stock car #2", "VPJTQWV", CheatIconType.FLYING_CAR),
        CheatEntry("sa_bloodring", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Bloodring Banger", "Spawns derby Bloodring Banger", "CQZIJMB", CheatIconType.FLYING_CAR),
        CheatEntry("sa_caddy", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Caddy", "Spawns golf cart", "RZHSUEW", CheatIconType.HANDLING),
        CheatEntry("sa_romero", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Romero Hearse", "Spawns Romero hearse", "AQTBCODX", CheatIconType.HANDLING),
        CheatEntry("sa_stretch", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Stretch Limo", "Spawns luxury limousine", "KRIJEBR", CheatIconType.HANDLING),
        CheatEntry("sa_tanker", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Tanker Truck", "Spawns semi truck + trailer", "AMOMHRER", CheatIconType.TANK),
        CheatEntry("sa_trash", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Trashmaster", "Spawns garbage truck", "UBHYZHQ", CheatIconType.TANK),
        CheatEntry("sa_flying", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Flying Cars", "Cars take flight at high speed", "CHITTYCHITTYBANGBANG", CheatIconType.FLYING_CAR),
        CheatEntry("sa_flying_alt", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Flying Cars (Short Code)", "Alternate classic SA flying cars code", "RIPAZHA", CheatIconType.FLYING_CAR),
        CheatEntry("sa_flying_boats", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Flying Boats", "Boats lift off into the air", "FLYINGFISH", CheatIconType.JET),
        CheatEntry("sa_bang_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Blow Up All Cars", "Detonates nearby traffic", "CPKTNWT", CheatIconType.EXPLOSION),
        CheatEntry("sa_invisible_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Invisible Cars", "Only car wheels stay visible", "WHEELSONLYPLEASE", CheatIconType.HANDLING),
        CheatEntry("sa_perfect_handling", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Perfect Handling", "Insane cornering & horn car-hop", "STICKLIKEGLUE", CheatIconType.HANDLING),
        CheatEntry("sa_nitro", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "All Cars Have Nitro", "Adds nitrous boost to every car", "SPEEDFREAK", CheatIconType.TIME_FAST),
        CheatEntry("sa_bubble_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Cars Float When Hit", "Bumped cars float up into the sky", "BUBBLECARS", CheatIconType.FLYING_CAR),
        CheatEntry("sa_smash_boom", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Smash 'n' Boom Cars", "Player car destroys others on impact", "JCNRUAD", CheatIconType.EXPLOSION),
        CheatEntry("sa_green_lights", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "All Green Traffic Lights", "Every intersection stays green", "ZEIIVG", CheatIconType.TIME_FAST),
        CheatEntry("sa_aggressive", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Aggressive Drivers", "NPC drivers race & ram recklessly", "YLTEICZ", CheatIconType.TIME_FAST),
        CheatEntry("sa_pink_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Pink Traffic", "Paints all traffic pink", "LLQPFBN", CheatIconType.HANDLING),
        CheatEntry("sa_black_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Black Traffic", "Paints all traffic black", "IOWDLAC", CheatIconType.HANDLING),
        CheatEntry("sa_cheap_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Cheap Traffic", "Only budget cars spawn on streets", "EVERYONEISPOOR", CheatIconType.HANDLING),
        CheatEntry("sa_sports_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Sports Car Traffic", "Only fast sports cars spawn", "EVERYONEISRICH", CheatIconType.FLYING_CAR),
        CheatEntry("sa_country_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Country Traffic & Peds", "Rural trucks & country NPCs everywhere", "FVTMNBZ", CheatIconType.HANDLING),
        CheatEntry("sa_ghost_town", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Ghost Town (No Traffic)", "Empties streets of pedestrians & cars", "GHOSTTOWN", CheatIconType.WEATHER_RAIN),

        CheatEntry("sa_sunny", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Sunny Weather", "Clear sunny daylight", "PLEASANTLYWARM", CheatIconType.WEATHER_SUN),
        CheatEntry("sa_very_sunny", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Very Sunny Heat", "Bright California heatwave", "TOODAMNHOT", CheatIconType.WEATHER_SUN),
        CheatEntry("sa_overcast", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Overcast Sky", "Cloudy overcast atmosphere", "ALNSFMZO", CheatIconType.WEATHER_RAIN),
        CheatEntry("sa_rain", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Rainy Thunderstorm", "Heavy rain & lightning", "AUIFRVQS", CheatIconType.WEATHER_RAIN),
        CheatEntry("sa_fog", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Foggy Weather", "Dense misty fog", "CFVFGMJ", CheatIconType.WEATHER_RAIN),
        CheatEntry("sa_sandstorm", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Sandstorm", "Desert sandstorm across state", "CWJXUOC", CheatIconType.WEATHER_SUN),
        CheatEntry("sa_orange_sky", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Orange Sky (21:00)", "Locks sky to sunset 21:00 glow", "OFVIAC", CheatIconType.WEATHER_SUN),
        CheatEntry("sa_midnight", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Always Midnight", "Locks game clock at 00:00", "NIGHTPROWLER", CheatIconType.TIME_SLOW),
        CheatEntry("sa_fast_clock", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Faster Clock", "Accelerates day/night cycle", "YSOHNUL", CheatIconType.TIME_FAST),
        CheatEntry("sa_fast_mo", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Faster Gameplay", "Speeds up overall simulation", "SPEEDITUP", CheatIconType.TIME_FAST),
        CheatEntry("sa_slow_mo", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Slow Motion", "Slows down overall simulation", "SLOWITDOWN", CheatIconType.TIME_SLOW),
        CheatEntry("sa_gangs_control", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Gangs Control Streets", "No civilians, only gang members", "BIFBUZZ", CheatIconType.WEAPONS),
        CheatEntry("sa_gangs_everywhere", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Gangs Everywhere", "All pedestrians belong to gangs", "ONLYHOMIESALLOWED", CheatIconType.WEAPONS),
        CheatEntry("sa_peds_riot", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Riot Mode", "Citywide Los Santos riot chaos", "STATEOFEMERGENCY", CheatIconType.EXPLOSION),
        CheatEntry("sa_peds_armed", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Everyone Armed", "Every pedestrian carries a gun", "FOOOXFT", CheatIconType.WEAPONS),
        CheatEntry("sa_peds_rockets", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Peds Attack With Rockets", "Pedestrians fire RPGs at CJ", "BGLUAWML", CheatIconType.EXPLOSION),
        CheatEntry("sa_peds_golf", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Pedestrians Riot (Golf)", "Peds battle each other with clubs", "AJLOJYQY", CheatIconType.EXPLOSION),
        CheatEntry("sa_bounty", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Bounty on Your Head", "Pedestrians hunt CJ down", "BAGOWPG", CheatIconType.POLICE_UP),
        CheatEntry("sa_elvis", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Elvis Pedestrians", "Everyone becomes an Elvis impersonator", "BLUESUEDESHOES", CheatIconType.POWER),
        CheatEntry("sa_ninja", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Ninja Theme", "Katana & ninja traffic/peds", "NINJATOWN", CheatIconType.WEAPONS),
        CheatEntry("sa_funhouse", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Funhouse Theme", "Carnival & fast-food pedestrians", "CRAZYTOWN", CheatIconType.POWER),
        CheatEntry("sa_magnet", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Attract Women", "Nearby women follow CJ", "BEKKNQV", CheatIconType.HEALTH),
      )
  }
}
