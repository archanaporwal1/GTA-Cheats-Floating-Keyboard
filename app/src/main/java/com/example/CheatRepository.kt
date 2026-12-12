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
  VICE_CITY("vc", "GTA: Vice City", "Vice City"),
  SAN_ANDREAS("sa", "GTA: San Andreas", "San Andreas"),
  LIBERTY_CITY_STORIES("lcs", "GTA: Liberty City Stories", "LCS"),
  VICE_CITY_STORIES("vcs", "GTA: Vice City Stories", "VCS"),
  CHINATOWN_WARS("cw", "GTA: Chinatown Wars", "Chinatown"),
  GTA_V("gtav", "GTA V (PC / Cloud)", "GTA V"),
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
  val variation: String = "Classic / Mobile",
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
  val keystrokeDelayMs: Long = 22L,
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
      GameTitle.LIBERTY_CITY_STORIES -> lcsCheats
      GameTitle.VICE_CITY_STORIES -> vcsCheats
      GameTitle.CHINATOWN_WARS -> chinatownWarsCheats
      GameTitle.GTA_V -> gtaVCheats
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
        variation = "User Custom",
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
        variation = "Combo Macro",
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
          variation = "Combo Macro",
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
          variation = "Combo Macro",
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
          variation = "Combo Macro",
          isCustom = true,
          macroCodes = listOf("ASPIRINE", "PRECIOUSPROTECTION", "NUTTERTOOLS", "LEAVEMEALONE"),
          macroGapMs = 150L,
        ),
        CheatEntry(
          id = "starter_macro_cw_god",
          game = GameTitle.CUSTOM,
          category = CheatCategory.PLAYER,
          label = "Starter Pack (Chinatown Wars)",
          description = "Full Health + Full Armor + $10k Cash + Tier 2 Weapons",
          code = "LIFEUP",
          iconType = CheatIconType.MACRO,
          variation = "Combo Macro",
          isCustom = true,
          macroCodes = listOf("LIFEUP", "SHELLY", "CASHIN", "LOADOB"),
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
              variation = if (macros.size > 1) "Combo Macro" else "User Custom",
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
      keystrokeDelayMs = prefs.getLong(KEY_DELAY_MS, 22L).coerceIn(10L, 50L),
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

    @Volatile
    private var sharedInstance: CheatRepository? = null

    fun getInstance(context: Context): CheatRepository {
      return sharedInstance ?: synchronized(this) {
        sharedInstance ?: CheatRepository(context.applicationContext).also {
          sharedInstance = it
        }
      }
    }

    fun sanitizeCheatCode(raw: String): String =
      raw.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    // 1. GTA III (Classic, v1.1+ Alt, Definitive Edition — 25 cheats)
    val gta3Cheats: List<CheatEntry> =
      listOf(
        CheatEntry("iii_health", GameTitle.GTA_III, CheatCategory.PLAYER, "Full Health & Repair Car", "Restores 100% health and repairs current vehicle", "GESUNDHEIT", CheatIconType.HEALTH, "Classic & Definitive"),
        CheatEntry("iii_armor", GameTitle.GTA_III, CheatCategory.PLAYER, "Full Armor", "Equips maximum body armor (v1.0 & Classic)", "TORTOISE", CheatIconType.ARMOR, "Classic"),
        CheatEntry("iii_armor_alt", GameTitle.GTA_III, CheatCategory.PLAYER, "Full Armor (v1.1+ / Definitive)", "Alternate armor spelling for v1.1+ & Definitive Ed.", "TURTOISE", CheatIconType.ARMOR, "Alt / Definitive"),
        CheatEntry("iii_weapons", GameTitle.GTA_III, CheatCategory.WEAPONS, "All Weapons", "Grants full Liberty City arsenal", "GUNSGUNSGUNS", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("iii_money", GameTitle.GTA_III, CheatCategory.PLAYER, "+$250,000 Cash", "Adds $250,000 immediately to cash balance", "IFIWEREARICHMAN", CheatIconType.MONEY, "Classic & Definitive"),
        CheatEntry("iii_skin", GameTitle.GTA_III, CheatCategory.PLAYER, "Change Pedestrian Outfit", "Cycles Claude's outfit to random NPC skin", "ILIKEDRESSINGUP", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("iii_gore", GameTitle.GTA_III, CheatCategory.PLAYER, "Increased Gore Mode", "Enables extra classic limb/gore physics", "NASTYLIMBSCHEAT", CheatIconType.EXPLOSION, "Classic"),
        CheatEntry("iii_wanted_clear", GameTitle.GTA_III, CheatCategory.WANTED, "Clear Wanted Level", "Removes all active police stars", "NOPOLICEPLEASE", CheatIconType.POLICE_DOWN, "Classic & Definitive"),
        CheatEntry("iii_wanted_up", GameTitle.GTA_III, CheatCategory.WANTED, "Raise Wanted Level", "Increases police wanted stars by 2", "MOREPOLICEPLEASE", CheatIconType.POLICE_UP, "Classic & Definitive"),
        CheatEntry("iii_tank", GameTitle.GTA_III, CheatCategory.VEHICLES, "Spawn Rhino Tank", "Drops an armored Rhino tank right ahead", "GIVEUSATANK", CheatIconType.TANK, "Classic & Definitive"),
        CheatEntry("iii_flying", GameTitle.GTA_III, CheatCategory.VEHICLES, "Flying Cars", "Enables low-gravity glider physics for cars", "CHITTYCITTYBB", CheatIconType.FLYING_CAR, "Classic & Definitive"),
        CheatEntry("iii_flying_alt", GameTitle.GTA_III, CheatCategory.VEHICLES, "Flying Cars (Alt Build)", "Alternate CHITTYCHITTYBB spelling for patched builds", "CHITTYCHITTYBB", CheatIconType.FLYING_CAR, "Alt Build"),
        CheatEntry("iii_invisible_cars", GameTitle.GTA_III, CheatCategory.VEHICLES, "Invisible Cars", "Only vehicle wheels remain visible", "ANICESETOFWHEELS", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("iii_bang", GameTitle.GTA_III, CheatCategory.VEHICLES, "Blow Up All Cars", "Detonates all nearby vehicles instantly", "BANGBANGBANG", CheatIconType.EXPLOSION, "Classic & Definitive"),
        CheatEntry("iii_handling", GameTitle.GTA_III, CheatCategory.VEHICLES, "Perfect Handling", "Boosts cornering grip and hydraulic jump", "CORNERSLIKEMAD", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("iii_clear_weather", GameTitle.GTA_III, CheatCategory.WORLD, "Clear Weather", "Switches sky to bright sunny daylight", "SKINCANCERFORME", CheatIconType.WEATHER_SUN, "Classic & Definitive"),
        CheatEntry("iii_cloudy_weather", GameTitle.GTA_III, CheatCategory.WORLD, "Cloudy Weather", "Overcast Liberty City skies", "ILIKESCOTLAND", CheatIconType.WEATHER_RAIN, "Classic & Definitive"),
        CheatEntry("iii_rain_weather", GameTitle.GTA_III, CheatCategory.WORLD, "Rainy Weather", "Triggers heavy rain and thunderstorm", "ILOVESCOTLAND", CheatIconType.WEATHER_RAIN, "Classic & Definitive"),
        CheatEntry("iii_fog_weather", GameTitle.GTA_III, CheatCategory.WORLD, "Foggy Weather", "Covers city streets in thick fog", "PEASOUP", CheatIconType.WEATHER_RAIN, "Classic & Definitive"),
        CheatEntry("iii_slow_mo", GameTitle.GTA_III, CheatCategory.WORLD, "Slow Motion", "Slows down game simulation speed", "BOOOOORING", CheatIconType.TIME_SLOW, "Classic & Definitive"),
        CheatEntry("iii_fast_mo", GameTitle.GTA_III, CheatCategory.WORLD, "Fast Motion", "Speeds up game simulation speed", "TIMEFLIESWHENYOU", CheatIconType.TIME_FAST, "Classic & Definitive"),
        CheatEntry("iii_fast_clock", GameTitle.GTA_III, CheatCategory.WORLD, "Speed Up Clock", "Accelerates day/night time progression", "MADWEATHER", CheatIconType.TIME_FAST, "Classic & Definitive"),
        CheatEntry("iii_ped_riot", GameTitle.GTA_III, CheatCategory.WORLD, "Pedestrian Riot", "All pedestrians fight each other", "ITSALLGOINGMAAAD", CheatIconType.EXPLOSION, "Classic & Definitive"),
        CheatEntry("iii_ped_hate", GameTitle.GTA_III, CheatCategory.WORLD, "All Peds Attack You", "Every pedestrian targets player", "NOBODYLIKESME", CheatIconType.POLICE_UP, "Classic & Definitive"),
        CheatEntry("iii_ped_weapons", GameTitle.GTA_III, CheatCategory.WEAPONS, "Armed Pedestrians", "All pedestrians carry weapons", "WEAPONSFORALL", CheatIconType.WEAPONS, "Classic & Definitive"),
      )

    // 2. GTA: Vice City (Classic, Character Skins, Definitive Edition — 57 cheats)
    val viceCityCheats: List<CheatEntry> =
      listOf(
        CheatEntry("vc_health", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Full Health", "Restores player health to 100%", "ASPIRINE", CheatIconType.HEALTH, "Classic & Definitive"),
        CheatEntry("vc_armor", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Full Armor", "Equips maximum body armor", "PRECIOUSPROTECTION", CheatIconType.ARMOR, "Classic & Definitive"),
        CheatEntry("vc_suicide", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Commit Suicide", "Instantly wastes Tommy", "ICANTTAKEITANYMORE", CheatIconType.EXPLOSION, "Classic & Definitive"),
        CheatEntry("vc_fat", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Fat Tommy", "Gives Tommy a heavy physique", "DEEPFRIEDMARSBARS", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("vc_thin", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Skinny Tommy", "Gives Tommy skinny arms & legs", "PROGRAMMER", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("vc_smoke", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Smoke Cigarette", "Tommy smokes a cigarette", "CERTAINDEATH", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("vc_outfit", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Random Ped Skin", "Switches player appearance randomly", "STILLLIKEDRESSINGUP", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("vc_skin_diaz", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Play as Ricardo Diaz", "Changes Tommy's skin to Ricardo Diaz", "CHEATSHAVEBEENCRACKED", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("vc_skin_lance", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Play as Lance Vance", "Changes Tommy's skin to Lance Vance", "LOOKLIKELANCE", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("vc_skin_ken", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Play as Ken Rosenberg", "Changes Tommy's skin to Ken Rosenberg", "MYSONISALAWYER", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("vc_skin_hilary", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Play as Hilary King", "Changes Tommy's skin to Hilary King", "LOOKLIKEHILARY", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("vc_skin_jezz", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Play as Jezz Torrent", "Changes Tommy's skin to Love Fist singer", "ROCKANDROLLMAN", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("vc_skin_dick", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Play as Dick (Love Fist)", "Changes Tommy's skin to Love Fist bassist", "WELOVEOURDICK", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("vc_skin_phil", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Play as Phil Cassidy", "Changes Tommy's skin to Phil Cassidy", "ONEARMEDBANDIT", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("vc_skin_sonny", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Play as Sonny Forelli", "Changes Tommy's skin to Sonny Forelli", "IDONTHAVETHEMONEYSONNY", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("vc_skin_mercedes", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Play as Mercedes Cortez", "Changes Tommy's skin to Mercedes Cortez", "FOXYLITTLETHING", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("vc_magnet", GameTitle.VICE_CITY, CheatCategory.PLAYER, "Ladies Magnet", "Women follow Tommy around Vice City", "FANNYMAGNET", CheatIconType.HEALTH, "Classic & Definitive"),
        CheatEntry("vc_chasestat", GameTitle.VICE_CITY, CheatCategory.WANTED, "Show Media Attention", "Displays current media attention meter", "CHASESTAT", CheatIconType.POLICE_UP, "Classic"),
        CheatEntry("vc_weapons_1", GameTitle.VICE_CITY, CheatCategory.WEAPONS, "Weapons Pack 1", "Street thug weapons loadout", "THUGSTOOLS", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("vc_weapons_2", GameTitle.VICE_CITY, CheatCategory.WEAPONS, "Weapons Pack 2", "Professional tactical weapons loadout", "PROFESSIONALTOOLS", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("vc_weapons_3", GameTitle.VICE_CITY, CheatCategory.WEAPONS, "Weapons Pack 3", "Heavy explosive & minigun arsenal", "NUTTERTOOLS", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("vc_wanted_clear", GameTitle.VICE_CITY, CheatCategory.WANTED, "Clear Wanted", "Drops active police wanted level to zero", "LEAVEMEALONE", CheatIconType.POLICE_DOWN, "Classic & Definitive"),
        CheatEntry("vc_wanted_up", GameTitle.VICE_CITY, CheatCategory.WANTED, "Raise Wanted", "Adds 2 stars to police wanted level", "YOUWONTTAKEMEALIVE", CheatIconType.POLICE_UP, "Classic & Definitive"),
        CheatEntry("vc_tank", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Tank", "Spawns an armored Rhino tank", "PANZER", CheatIconType.TANK, "Classic & Definitive"),
        CheatEntry("vc_bloodring1", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Bloodring Banger", "Spawns Bloodring Banger #1", "TRAVELINSTYLE", CheatIconType.FLYING_CAR, "Classic & Definitive"),
        CheatEntry("vc_bloodring2", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Bloodring Banger 2", "Spawns Bloodring Banger #2", "GETTHEREQUICKLY", CheatIconType.FLYING_CAR, "Classic & Definitive"),
        CheatEntry("vc_sabre", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Sabre Turbo", "Spawns classic Sabre Turbo muscle car", "GETTHEREFAST", CheatIconType.FLYING_CAR, "Classic & Definitive"),
        CheatEntry("vc_hotring1", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Hotring Racer 1", "Spawns Hotring Racer #1", "GETTHEREVERYFASTINDEED", CheatIconType.FLYING_CAR, "Classic & Definitive"),
        CheatEntry("vc_hotring2", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Hotring Racer 2", "Spawns Hotring Racer #2", "GETTHEREAMAZINGLYFAST", CheatIconType.FLYING_CAR, "Classic & Definitive"),
        CheatEntry("vc_hearse", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Romero Hearse", "Spawns Romero's Hearse", "THELASTRIDE", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("vc_limo", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Love Fist Limo", "Spawns rockstar stretch limousine", "ROCKANDROLLCAR", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("vc_trash", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Trashmaster", "Spawns heavy garbage truck", "RUBBISHCAR", CheatIconType.TANK, "Classic & Definitive"),
        CheatEntry("vc_caddy", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Spawn Caddie", "Spawns Leaf Links golf cart", "BETTERTHANWALKING", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("vc_flying", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Flying Cars", "Lets cars soar through the skyline", "COMEFLYWITHME", CheatIconType.FLYING_CAR, "Classic & Definitive"),
        CheatEntry("vc_airship", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Flying Boats", "Boats briefly glide into the air", "AIRSHIP", CheatIconType.JET, "Classic & Definitive"),
        CheatEntry("vc_seaways", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Drive on Water", "Vehicles float and drive over oceans", "SEAWAYS", CheatIconType.WATER_CAR, "Classic & Definitive"),
        CheatEntry("vc_bang", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Blow Up Cars", "Destroys all nearby vehicles", "BIGBANG", CheatIconType.EXPLOSION, "Classic & Definitive"),
        CheatEntry("vc_grip", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Perfect Handling", "Max grip and horn car-hop", "GRIPISEVERYTHING", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("vc_invisible", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Invisible Cars", "Only wheels and drivers stay visible", "WHEELSAREALLINEED", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("vc_bigwheels", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "Big Wheels", "Enlarges wheels on sports cars", "LOADSOFLITTLETHINGS", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("vc_pink", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "All Cars Pink", "Paints Vice City traffic pink", "AHAIRDRESSERSCAR", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("vc_black", GameTitle.VICE_CITY, CheatCategory.VEHICLES, "All Cars Black", "Paints Vice City traffic jet black", "IWANTITPAINTEDBLACK", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("vc_greenlight", GameTitle.VICE_CITY, CheatCategory.WORLD, "All Green Lights", "Turns every traffic signal green", "GREENLIGHT", CheatIconType.TIME_FAST, "Classic & Definitive"),
        CheatEntry("vc_aggressive", GameTitle.VICE_CITY, CheatCategory.WORLD, "Aggressive Drivers", "Traffic drives fast and aggressively", "MIAMITRAFFIC", CheatIconType.TIME_FAST, "Classic & Definitive"),
        CheatEntry("vc_sunny", GameTitle.VICE_CITY, CheatCategory.WORLD, "Sunny Weather", "Bright sunny Vice City sky", "ALOVELYDAY", CheatIconType.WEATHER_SUN, "Classic & Definitive"),
        CheatEntry("vc_partly_cloudy", GameTitle.VICE_CITY, CheatCategory.WORLD, "Light Clouds", "Pleasant partly cloudy sky", "APLEASANTDAY", CheatIconType.WEATHER_SUN, "Classic & Definitive"),
        CheatEntry("vc_overcast", GameTitle.VICE_CITY, CheatCategory.WORLD, "Very Cloudy", "Heavy overcast clouds", "ABITDRIEG", CheatIconType.WEATHER_RAIN, "Classic & Definitive"),
        CheatEntry("vc_storm", GameTitle.VICE_CITY, CheatCategory.WORLD, "Stormy Rain", "Thunderstorm and pouring rain", "CATSANDDOGS", CheatIconType.WEATHER_RAIN, "Classic & Definitive"),
        CheatEntry("vc_fog", GameTitle.VICE_CITY, CheatCategory.WORLD, "Dense Fog", "Thick Vice City fog", "CANTSEEATHING", CheatIconType.WEATHER_RAIN, "Classic & Definitive"),
        CheatEntry("vc_fast_clock", GameTitle.VICE_CITY, CheatCategory.WORLD, "Fast Clock", "Accelerates in-game clock", "LIFEISPASSINGMEBY", CheatIconType.TIME_FAST, "Classic & Definitive"),
        CheatEntry("vc_fast_mo", GameTitle.VICE_CITY, CheatCategory.WORLD, "Fast Gameplay", "Speeds up overall gameplay", "ONSPEED", CheatIconType.TIME_FAST, "Classic & Definitive"),
        CheatEntry("vc_slow_mo", GameTitle.VICE_CITY, CheatCategory.WORLD, "Slow Motion", "Slows down overall gameplay", "BOOOOOORING", CheatIconType.TIME_SLOW, "Classic & Definitive"),
        CheatEntry("vc_riot", GameTitle.VICE_CITY, CheatCategory.WORLD, "Pedestrian Riot", "Pedestrians brawl across the city", "FIGHTFIGHTFIGHT", CheatIconType.EXPLOSION, "Classic & Definitive"),
        CheatEntry("vc_ped_hate", GameTitle.VICE_CITY, CheatCategory.WORLD, "Peds Attack Tommy", "All pedestrians target you", "NOBODYLIKESME", CheatIconType.POLICE_UP, "Classic & Definitive"),
        CheatEntry("vc_ped_weapons", GameTitle.VICE_CITY, CheatCategory.WEAPONS, "Armed Pedestrians", "All pedestrians carry firearms", "OURGODGIVENRIGHTTOBEARARMS", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("vc_chicks_guns", GameTitle.VICE_CITY, CheatCategory.WEAPONS, "Bikini Peds Armed", "Female NPCs carry weapons", "CHICKSWITHGUNS", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("vc_hopingirl", GameTitle.VICE_CITY, CheatCategory.WORLD, "Peds Board Your Car", "Nearby pedestrians enter your vehicle", "HOPINGIRL", CheatIconType.POWER, "Classic & Definitive"),
      )

    // 3. GTA: San Andreas (Classic Phrase, Original Short Hash, & Definitive Edition — 114 cheats)
    val sanAndreasCheats: List<CheatEntry> =
      listOf(
        // Player & Stats
        CheatEntry("sa_hesoyam", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Health, Armor & $250k", "Full health, armor, vehicle repair & $250,000", "HESOYAM", CheatIconType.HEALTH, "Classic & Definitive"),
        CheatEntry("sa_inf_health", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Infinite Health", "Immunity to bullets, punches, and fire", "BAGUVIX", CheatIconType.ARMOR, "Classic & Definitive"),
        CheatEntry("sa_inf_oxygen", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Infinite Oxygen", "Unlimited underwater lung capacity", "CVWKXAM", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("sa_inf_oxygen_alt", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Infinite Oxygen (Phrase)", "Alternate phrase variation for Infinite Oxygen", "MANFROMATLANTIS", CheatIconType.POWER, "Alt Phrase"),
        CheatEntry("sa_inf_sprint", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Infinite Sprint", "Unlimited stamina while sprinting", "VKYPQCF", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("sa_never_hungry", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Never Hungry", "Disables CJ's hunger depletion", "AEDUWNV", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("sa_super_punch", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Super Punch", "Extreme melee knockout power", "IAVENJQ", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("sa_super_punch_alt", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Super Punch (Phrase)", "Alternate phrase variation for Super Punch", "STINGLIKEABEE", CheatIconType.POWER, "Alt Phrase"),
        CheatEntry("sa_mega_jump", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Mega Jump", "Jump 10x higher across rooftops", "KANGAROO", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("sa_bmx_jump", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Huge BMX Bunny Hop", "Jump massive heights on bicycles", "CJPHONEHOME", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("sa_max_muscle", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Max Muscle", "Maximizes CJ's muscle stat", "BUFFMEUP", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("sa_max_muscle_hash", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Max Muscle (Short Hash)", "Original hash code variation for Max Muscle", "JYSDSOD", CheatIconType.POWER, "Short Hash"),
        CheatEntry("sa_max_fat", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Max Fat", "Maximizes CJ's fat stat", "BTCDBCB", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("sa_skinny", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Skinny CJ", "Resets both fat and muscle to zero", "KVGYZQK", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("sa_respect", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Max Respect", "Maximizes Grove Street respect", "WORSHIPME", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("sa_respect_hash", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Max Respect (Short Hash)", "Original hash code variation for Max Respect", "OGXSDAG", CheatIconType.POWER, "Short Hash"),
        CheatEntry("sa_sex_appeal", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Max Sex Appeal", "Maximizes CJ's sex appeal stat", "HELLOLADIES", CheatIconType.HEALTH, "Classic & Definitive"),
        CheatEntry("sa_sex_appeal_hash", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Max Sex Appeal (Short Hash)", "Original hash code variation for Max Sex Appeal", "EHIBXQS", CheatIconType.HEALTH, "Short Hash"),
        CheatEntry("sa_vehicle_skill", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Max Vehicle Skills", "Maxes driving, flying, bike & cycling", "NATURALTALENT", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("sa_vehicle_skill_hash", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Max Vehicle Skills (Short Hash)", "Original hash code variation for Max Vehicle Skills", "VQIMAHA", CheatIconType.HANDLING, "Short Hash"),
        CheatEntry("sa_magnet", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Attract Women", "Nearby women follow CJ", "BEKKNQV", CheatIconType.HEALTH, "Classic & Definitive"),
        CheatEntry("sa_suicide", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Commit Suicide", "Instantly wastes CJ", "GOODBYECRUELWORLD", CheatIconType.EXPLOSION, "Classic & Definitive"),
        CheatEntry("sa_suicide_hash", GameTitle.SAN_ANDREAS, CheatCategory.PLAYER, "Commit Suicide (Short Hash)", "Original hash code variation for Commit Suicide", "SZCMAWO", CheatIconType.EXPLOSION, "Short Hash"),

        // Weapons
        CheatEntry("sa_weapons_1", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Weapons Set 1", "Thug weapons pack (Bat, Pistol, Shotgun, AK47)", "LXGIWYL", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("sa_weapons_2", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Weapons Set 2", "Professional pack (M4, Sniper, Desert Eagle)", "PROFESSIONALSKIT", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("sa_weapons_2_hash", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Weapons Set 2 (Short Hash)", "Original hash code for Professional Weapons Set 2", "KJKSZPJ", CheatIconType.WEAPONS, "Short Hash"),
        CheatEntry("sa_weapons_3", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Weapons Set 3", "Heavy arsenal (Chainsaw, RPG, Heatseeker)", "UZUMYMW", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("sa_inf_ammo", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Infinite Ammo & No Reload", "Unlimited magazine & reserve ammo", "FULLCLIP", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("sa_inf_ammo_hash", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Infinite Ammo (Short Hash)", "Original hash code variation for Infinite Ammo", "WANRLTW", CheatIconType.WEAPONS, "Short Hash"),
        CheatEntry("sa_hitman", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Hitman Weapon Skills", "Dual-wield & max weapon mastery", "NCSGDAG", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("sa_hitman_alt", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Hitman Weapon Skills (Phrase)", "Alternate phrase variation for Hitman stats", "PROFESSIONALKILLER", CheatIconType.WEAPONS, "Alt Phrase"),
        CheatEntry("sa_driveby", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Free Aim While Driving", "Full manual aiming inside vehicles", "OUIQDMW", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("sa_parachute", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Spawn Parachute", "Equips a parachute on CJ's back", "AIYPWZQP", CheatIconType.JETPACK, "Classic & Definitive"),
        CheatEntry("sa_recruit_pistol", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Recruit Anyone (9mm)", "Recruits any pedestrian with a 9mm pistol", "SJMAHPE", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("sa_recruit_rpg", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Recruit Anyone (Rockets)", "Recruits any pedestrian with an RPG launcher", "ZSOXFSQ", CheatIconType.WEAPONS, "Classic & Definitive"),

        // Wanted
        CheatEntry("sa_never_wanted", GameTitle.SAN_ANDREAS, CheatCategory.WANTED, "Never Wanted", "Locks wanted level permanently at zero", "AEZAKMI", CheatIconType.POLICE_DOWN, "Classic & Definitive"),
        CheatEntry("sa_clear_wanted", GameTitle.SAN_ANDREAS, CheatCategory.WANTED, "Clear Wanted Level", "Clears current police wanted stars", "ASNAEB", CheatIconType.POLICE_DOWN, "Classic & Definitive"),
        CheatEntry("sa_clear_wanted_alt", GameTitle.SAN_ANDREAS, CheatCategory.WANTED, "Clear Wanted (Phrase)", "Alternate phrase variation for Clear Wanted", "TURNDOWNTHEHEAT", CheatIconType.POLICE_DOWN, "Alt Phrase"),
        CheatEntry("sa_wanted_up", GameTitle.SAN_ANDREAS, CheatCategory.WANTED, "Raise Wanted (+2 Stars)", "Increases police wanted stars by 2", "OSRBLHH", CheatIconType.POLICE_UP, "Classic & Definitive"),
        CheatEntry("sa_wanted_up_alt", GameTitle.SAN_ANDREAS, CheatCategory.WANTED, "Raise Wanted (Phrase)", "Alternate phrase variation for Raise Wanted", "TURNUPTHEHEAT", CheatIconType.POLICE_UP, "Alt Phrase"),
        CheatEntry("sa_six_stars", GameTitle.SAN_ANDREAS, CheatCategory.WANTED, "6-Star Wanted Level", "Instant maximum military wanted level", "BRINGITON", CheatIconType.POLICE_UP, "Classic & Definitive"),
        CheatEntry("sa_six_stars_hash", GameTitle.SAN_ANDREAS, CheatCategory.WANTED, "6-Star Wanted (Short Hash)", "Original hash code variation for 6-Star Wanted", "LJSPQK", CheatIconType.POLICE_UP, "Short Hash"),

        // Vehicles
        CheatEntry("sa_hydra", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Hydra Jet", "Spawns a VTOL Hydra fighter jet", "JUMPJET", CheatIconType.JET, "Classic & Definitive"),
        CheatEntry("sa_tank", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Rhino Tank", "Spawns a heavy Rhino tank", "AIWPRTON", CheatIconType.TANK, "Classic & Definitive"),
        CheatEntry("sa_jetpack", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Jetpack", "Equips a rocket-powered jetpack", "ROCKETMAN", CheatIconType.JETPACK, "Classic & Definitive"),
        CheatEntry("sa_jetpack_hash", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Jetpack (Short Hash)", "Original hash code variation for Jetpack", "YECGAA", CheatIconType.JETPACK, "Short Hash"),
        CheatEntry("sa_hunter", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Hunter Chopper", "Spawns military attack helicopter", "OHDUDE", CheatIconType.JET, "Classic & Definitive"),
        CheatEntry("sa_stunt", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Stuntplane", "Spawns aerobatic stunt airplane", "URKQSRK", CheatIconType.JET, "Classic & Definitive"),
        CheatEntry("sa_stunt_alt", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Stuntplane (Phrase)", "Alternate phrase variation for Stuntplane", "FLYINGTOSTUNT", CheatIconType.JET, "Alt Phrase"),
        CheatEntry("sa_vortex", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Vortex Hovercraft", "Spawns amphibious hovercraft", "KGGGDKP", CheatIconType.WATER_CAR, "Classic & Definitive"),
        CheatEntry("sa_monster", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Monster Truck", "Spawns oversized monster truck", "AGBDLCID", CheatIconType.TANK, "Classic & Definitive"),
        CheatEntry("sa_monster_alt", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Monster Truck (Phrase)", "Alternate phrase variation for Monster Truck", "MONSTERMASH", CheatIconType.TANK, "Alt Phrase"),
        CheatEntry("sa_quad", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Quadbike", "Spawns off-road ATV quad", "FOURWHEELFUN", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("sa_dozer", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Bulldozer", "Spawns heavy construction dozer", "EEGCYXT", CheatIconType.TANK, "Classic & Definitive"),
        CheatEntry("sa_dozer_alt", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Bulldozer (Phrase)", "Alternate phrase variation for Bulldozer", "ITSALLBULL", CheatIconType.TANK, "Alt Phrase"),
        CheatEntry("sa_rancher", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Rancher", "Spawns 4x4 Rancher SUV", "JQNTDMH", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("sa_hotring1", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Hotring Racer 1", "Spawns Hotring stock car #1", "PDNEJOH", CheatIconType.FLYING_CAR, "Classic & Definitive"),
        CheatEntry("sa_hotring2", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Hotring Racer 2", "Spawns Hotring stock car #2", "VPJTQWV", CheatIconType.FLYING_CAR, "Classic & Definitive"),
        CheatEntry("sa_bloodring", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Bloodring Banger", "Spawns derby Bloodring Banger", "CQZIJMB", CheatIconType.FLYING_CAR, "Classic & Definitive"),
        CheatEntry("sa_bloodring_alt", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Bloodring (Phrase)", "Alternate phrase variation for Bloodring Banger", "OLDSPEEDDEMON", CheatIconType.FLYING_CAR, "Alt Phrase"),
        CheatEntry("sa_caddy", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Caddy", "Spawns golf cart", "RZHSUEW", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("sa_caddy_alt", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Caddy (Phrase)", "Alternate phrase variation for Golf Cart", "18HOLES", CheatIconType.HANDLING, "Alt Phrase"),
        CheatEntry("sa_romero", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Romero Hearse", "Spawns Romero hearse", "AQTBCODX", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("sa_romero_alt", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Romero (Phrase)", "Alternate phrase variation for Romero", "WHERESTHEFUNERAL", CheatIconType.HANDLING, "Alt Phrase"),
        CheatEntry("sa_stretch", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Stretch Limo", "Spawns luxury limousine", "KRIJEBR", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("sa_stretch_alt", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Stretch Limo (Phrase)", "Alternate phrase variation for Stretch Limo", "CELEBRITYSTATUS", CheatIconType.HANDLING, "Alt Phrase"),
        CheatEntry("sa_tanker", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Tanker Truck", "Spawns semi truck + trailer", "AMOMHRER", CheatIconType.TANK, "Classic & Definitive"),
        CheatEntry("sa_trash", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Trashmaster", "Spawns garbage truck", "UBHYZHQ", CheatIconType.TANK, "Classic & Definitive"),
        CheatEntry("sa_trash_alt", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Spawn Trashmaster (Phrase)", "Alternate phrase variation for Trashmaster", "TRUEGRIME", CheatIconType.TANK, "Alt Phrase"),
        CheatEntry("sa_flying", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Flying Cars", "Cars take flight at high speed", "CHITTYCHITTYBANGBANG", CheatIconType.FLYING_CAR, "Classic & Definitive"),
        CheatEntry("sa_flying_alt", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Flying Cars (Short Code)", "Classic SA flying cars short code", "RIPAZHA", CheatIconType.FLYING_CAR, "Short Hash"),
        CheatEntry("sa_flying_boats", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Flying Boats", "Boats lift off into the air", "FLYINGFISH", CheatIconType.JET, "Classic & Definitive"),
        CheatEntry("sa_bang_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Blow Up All Cars", "Detonates nearby traffic", "CPKTNWT", CheatIconType.EXPLOSION, "Classic & Definitive"),
        CheatEntry("sa_bang_cars_alt", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Blow Up Cars (Phrase)", "Alternate phrase variation for Blow Up Cars", "ALLCARSGOBOOM", CheatIconType.EXPLOSION, "Alt Phrase"),
        CheatEntry("sa_invisible_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Invisible Cars", "Only car wheels stay visible", "WHEELSONLYPLEASE", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("sa_perfect_handling", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Perfect Handling", "Insane cornering & horn car-hop", "STICKLIKEGLUE", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("sa_perfect_handling_hash", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Perfect Handling (Short Hash)", "Original hash code variation for Perfect Handling", "PGGOMOY", CheatIconType.HANDLING, "Short Hash"),
        CheatEntry("sa_nitro", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "All Cars Have Nitro", "Adds nitrous boost to every car", "SPEEDFREAK", CheatIconType.TIME_FAST, "Classic & Definitive"),
        CheatEntry("sa_nitro_hash", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "All Cars Have Nitro (Short Hash)", "Original hash code variation for Nitro Cars", "COXEFGU", CheatIconType.TIME_FAST, "Short Hash"),
        CheatEntry("sa_bubble_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Cars Float When Hit", "Bumped cars float up into the sky", "BUBBLECARS", CheatIconType.FLYING_CAR, "Classic & Definitive"),
        CheatEntry("sa_smash_boom", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Smash 'n' Boom Cars", "Player car destroys others on impact", "JCNRUAD", CheatIconType.EXPLOSION, "Classic & Definitive"),
        CheatEntry("sa_green_lights", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "All Green Traffic Lights", "Every intersection stays green", "ZEIIVG", CheatIconType.TIME_FAST, "Classic & Definitive"),
        CheatEntry("sa_aggressive", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Aggressive Drivers", "NPC drivers race & ram recklessly", "YLTEICZ", CheatIconType.TIME_FAST, "Classic & Definitive"),
        CheatEntry("sa_pink_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Pink Traffic", "Paints all traffic pink", "LLQPFBN", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("sa_black_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Black Traffic", "Paints all traffic black", "IOWDLAC", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("sa_cheap_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Cheap Traffic", "Only budget cars spawn on streets", "EVERYONEISPOOR", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("sa_cheap_cars_hash", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Cheap Traffic (Short Hash)", "Original hash code variation for Cheap Traffic", "BGKGTJH", CheatIconType.HANDLING, "Short Hash"),
        CheatEntry("sa_sports_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Sports Car Traffic", "Only fast sports cars spawn", "EVERYONEISRICH", CheatIconType.FLYING_CAR, "Classic & Definitive"),
        CheatEntry("sa_sports_cars_hash", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Sports Traffic (Short Hash)", "Original hash code variation for Sports Traffic", "GUSNHDE", CheatIconType.FLYING_CAR, "Short Hash"),
        CheatEntry("sa_country_cars", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Country Traffic & Peds", "Rural trucks & country NPCs everywhere", "FVTMNBZ", CheatIconType.HANDLING, "Classic & Definitive"),
        CheatEntry("sa_country_cars_hash", GameTitle.SAN_ANDREAS, CheatCategory.VEHICLES, "Country Traffic (Short Hash)", "Original hash code variation for Country Traffic", "BMTPWHR", CheatIconType.HANDLING, "Short Hash"),

        // World, Weather & Time
        CheatEntry("sa_ghost_town", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Ghost Town (No Traffic)", "Empties streets of pedestrians & cars", "GHOSTTOWN", CheatIconType.WEATHER_RAIN, "Classic & Definitive"),
        CheatEntry("sa_ghost_town_hash", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Reduced Traffic (Short Hash)", "Original hash code variation for Ghost Town", "THGLOJ", CheatIconType.WEATHER_RAIN, "Short Hash"),
        CheatEntry("sa_sunny", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Sunny Weather", "Clear sunny daylight", "PLEASANTLYWARM", CheatIconType.WEATHER_SUN, "Classic & Definitive"),
        CheatEntry("sa_sunny_hash", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Sunny Weather (Short Hash)", "Original hash code variation for Sunny Weather", "AFZLLQLL", CheatIconType.WEATHER_SUN, "Short Hash"),
        CheatEntry("sa_very_sunny", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Very Sunny Heat", "Bright California heatwave", "TOODAMNHOT", CheatIconType.WEATHER_SUN, "Classic & Definitive"),
        CheatEntry("sa_very_sunny_hash", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Very Sunny (Short Hash)", "Original hash code variation for Very Sunny", "ICIKPYH", CheatIconType.WEATHER_SUN, "Short Hash"),
        CheatEntry("sa_overcast", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Overcast Sky", "Cloudy overcast atmosphere", "ALNSFMZO", CheatIconType.WEATHER_RAIN, "Classic & Definitive"),
        CheatEntry("sa_rain", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Rainy Thunderstorm", "Heavy rain & lightning", "AUIFRVQS", CheatIconType.WEATHER_RAIN, "Classic & Definitive"),
        CheatEntry("sa_fog", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Foggy Weather", "Dense misty fog", "CFVFGMJ", CheatIconType.WEATHER_RAIN, "Classic & Definitive"),
        CheatEntry("sa_sandstorm", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Sandstorm", "Desert sandstorm across state", "CWJXUOC", CheatIconType.WEATHER_SUN, "Classic & Definitive"),
        CheatEntry("sa_orange_sky", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Orange Sky (21:00)", "Locks sky to sunset 21:00 glow", "OFVIAC", CheatIconType.WEATHER_SUN, "Classic & Definitive"),
        CheatEntry("sa_midnight", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Always Midnight", "Locks game clock at 00:00", "NIGHTPROWLER", CheatIconType.TIME_SLOW, "Classic & Definitive"),
        CheatEntry("sa_midnight_hash", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Always Midnight (Short Hash)", "Original hash code variation for Always Midnight", "XJVSNAJ", CheatIconType.TIME_SLOW, "Short Hash"),
        CheatEntry("sa_fast_clock", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Faster Clock", "Accelerates day/night cycle", "YSOHNUL", CheatIconType.TIME_FAST, "Classic & Definitive"),
        CheatEntry("sa_fast_mo", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Faster Gameplay", "Speeds up overall simulation", "SPEEDITUP", CheatIconType.TIME_FAST, "Classic & Definitive"),
        CheatEntry("sa_fast_mo_hash", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Faster Gameplay (Short Hash)", "Original hash code variation for Faster Gameplay", "PPGWJHT", CheatIconType.TIME_FAST, "Short Hash"),
        CheatEntry("sa_slow_mo", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Slow Motion", "Slows down overall simulation", "SLOWITDOWN", CheatIconType.TIME_SLOW, "Classic & Definitive"),
        CheatEntry("sa_slow_mo_hash", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Slow Motion (Short Hash)", "Original hash code variation for Slow Motion", "LIYOAAY", CheatIconType.TIME_SLOW, "Short Hash"),
        CheatEntry("sa_gangs_control", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Gangs Control Streets", "No civilians, only gang members", "BIFBUZZ", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("sa_gangs_everywhere", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Gangs Everywhere", "All pedestrians belong to gangs", "ONLYHOMIESALLOWED", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("sa_gangs_hash", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Gangs Everywhere (Short Hash)", "Original hash code variation for Gangs Everywhere", "MROEMZH", CheatIconType.WEAPONS, "Short Hash"),
        CheatEntry("sa_peds_riot", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Riot Mode", "Citywide Los Santos riot chaos", "STATEOFEMERGENCY", CheatIconType.EXPLOSION, "Classic & Definitive"),
        CheatEntry("sa_peds_riot_hash", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Riot Mode (Short Hash)", "Original hash code variation for Riot Mode", "IOJUFZN", CheatIconType.EXPLOSION, "Short Hash"),
        CheatEntry("sa_peds_armed", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Everyone Armed", "Every pedestrian carries a gun", "FOOOXFT", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("sa_peds_rockets", GameTitle.SAN_ANDREAS, CheatCategory.WEAPONS, "Peds Attack With Rockets", "Pedestrians fire RPGs at CJ", "BGLUAWML", CheatIconType.EXPLOSION, "Classic & Definitive"),
        CheatEntry("sa_peds_golf", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Pedestrians Riot (Golf)", "Peds battle each other with clubs", "AJLOJYQY", CheatIconType.EXPLOSION, "Classic & Definitive"),
        CheatEntry("sa_bounty", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Bounty on Your Head", "Pedestrians hunt CJ down", "BAGOWPG", CheatIconType.POLICE_UP, "Classic & Definitive"),
        CheatEntry("sa_elvis", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Elvis Pedestrians", "Everyone becomes an Elvis impersonator", "BLUESUEDESHOES", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("sa_elvis_hash", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Elvis Peds (Short Hash)", "Original hash code variation for Elvis Peds", "ASBHGRB", CheatIconType.POWER, "Short Hash"),
        CheatEntry("sa_ninja", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Ninja Theme", "Katana & ninja traffic/peds", "NINJATOWN", CheatIconType.WEAPONS, "Classic & Definitive"),
        CheatEntry("sa_ninja_hash", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Ninja Theme (Short Hash)", "Original hash code variation for Ninja Theme", "AFPHULTL", CheatIconType.WEAPONS, "Short Hash"),
        CheatEntry("sa_funhouse", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Funhouse Theme", "Carnival & fast-food pedestrians", "CRAZYTOWN", CheatIconType.POWER, "Classic & Definitive"),
        CheatEntry("sa_funhouse_hash", GameTitle.SAN_ANDREAS, CheatCategory.WORLD, "Funhouse Theme (Short Hash)", "Original hash code variation for Funhouse Theme", "PRIEBJ", CheatIconType.POWER, "Short Hash"),
      )

    // 4. GTA: Liberty City Stories (Mobile / PSP / Emulator Keyboard Presets — 24 cheats)
    val lcsCheats: List<CheatEntry> =
      listOf(
        CheatEntry("lcs_health", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.PLAYER, "Full Health", "PSP/Mobile: L1, R1, X, L1, R1, Square, L1, R1", "LCSHEALTH", CheatIconType.HEALTH, "Mobile / PSP"),
        CheatEntry("lcs_armor", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.PLAYER, "Full Armor", "PSP/Mobile: L1, R1, Circle, L1, R1, X, L1, R1", "LCSARMOR", CheatIconType.ARMOR, "Mobile / PSP"),
        CheatEntry("lcs_money", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.PLAYER, "+$250,000 Cash", "PSP/Mobile: L1, R1, Triangle, L1, R1, Circle, L1, R1", "LCSCASH", CheatIconType.MONEY, "Mobile / PSP"),
        CheatEntry("lcs_suicide", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.PLAYER, "Commit Suicide", "PSP/Mobile: L1, Down, Left, R1, X, Circle, Up, Triangle", "LCSWASTED", CheatIconType.EXPLOSION, "Mobile / PSP"),
        CheatEntry("lcs_weapons1", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.WEAPONS, "Weapons Set 1", "PSP/Mobile: Up, Square, Square, Down, Left, Square, Square, Right", "LCSWEAPONS1", CheatIconType.WEAPONS, "Mobile / PSP"),
        CheatEntry("lcs_weapons2", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.WEAPONS, "Weapons Set 2", "PSP/Mobile: Up, Circle, Circle, Down, Left, Circle, Circle, Right", "LCSWEAPONS2", CheatIconType.WEAPONS, "Mobile / PSP"),
        CheatEntry("lcs_weapons3", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.WEAPONS, "Weapons Set 3", "PSP/Mobile: Up, X, X, Down, Left, X, X, Right", "LCSWEAPONS3", CheatIconType.WEAPONS, "Mobile / PSP"),
        CheatEntry("lcs_wanted_clear", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.WANTED, "Clear Wanted Level", "PSP/Mobile: L1, L1, Triangle, R1, R1, X, Square, Circle", "LCSNOCOPS", CheatIconType.POLICE_DOWN, "Mobile / PSP"),
        CheatEntry("lcs_wanted_up", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.WANTED, "Raise Wanted Level", "PSP/Mobile: L1, R1, Square, L1, R1, Triangle, L1, R1", "LCSMORESARS", CheatIconType.POLICE_UP, "Mobile / PSP"),
        CheatEntry("lcs_tank", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.VEHICLES, "Spawn Rhino Tank", "PSP/Mobile: L1, L1, Left, L1, L1, Right, Triangle, Circle", "LCSTANK", CheatIconType.TANK, "Mobile / PSP"),
        CheatEntry("lcs_trash", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.VEHICLES, "Spawn Trashmaster", "PSP/Mobile: Triangle, Circle, Down, Triangle, Circle, Up, L1, L1", "LCSTRASH", CheatIconType.TANK, "Mobile / PSP"),
        CheatEntry("lcs_bang", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.VEHICLES, "Destroy All Cars", "PSP/Mobile: L1, L1, Left, L1, L1, Right, X, Square", "LCSBANG", CheatIconType.EXPLOSION, "Mobile / PSP"),
        CheatEntry("lcs_water", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.VEHICLES, "Drive on Water", "PSP/Mobile: Circle, X, Down, Circle, X, Up, L1, L1", "LCSWATER", CheatIconType.WATER_CAR, "Mobile / PSP"),
        CheatEntry("lcs_traction", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.VEHICLES, "Perfect Traction", "PSP/Mobile: L1, Up, Left, R1, Triangle, Circle, Down, X", "LCSGRIP", CheatIconType.HANDLING, "Mobile / PSP"),
        CheatEntry("lcs_chrome", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.VEHICLES, "Chrome Cars", "PSP/Mobile: Triangle, R1, L1, Down, Down, R1, R1, Triangle", "LCSCHROME", CheatIconType.HANDLING, "Mobile / PSP"),
        CheatEntry("lcs_black", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.VEHICLES, "Black Cars", "PSP/Mobile: Circle, Circle, R1, Triangle, Triangle, L1, Square, Square", "LCSBLACK", CheatIconType.HANDLING, "Mobile / PSP"),
        CheatEntry("lcs_white", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.VEHICLES, "White Cars", "PSP/Mobile: X, X, R1, Circle, Circle, L1, Triangle, Triangle", "LCSWHITE", CheatIconType.HANDLING, "Mobile / PSP"),
        CheatEntry("lcs_greenlight", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.WORLD, "All Green Lights", "PSP/Mobile: Triangle, Triangle, R1, Square, Square, L1, X, X", "LCSGREEN", CheatIconType.TIME_FAST, "Mobile / PSP"),
        CheatEntry("lcs_sunny", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.WORLD, "Sunny Weather", "PSP/Mobile: L1, L1, Circle, R1, R1, Square, Triangle, X", "LCSSUNNY", CheatIconType.WEATHER_SUN, "Mobile / PSP"),
        CheatEntry("lcs_rain", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.WORLD, "Rainy Weather", "PSP/Mobile: Up, Down, Circle, Up, Down, Square, L1, R1", "LCSRAIN", CheatIconType.WEATHER_RAIN, "Mobile / PSP"),
        CheatEntry("lcs_fog", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.WORLD, "Foggy Weather", "PSP/Mobile: Up, Down, Triangle, Up, Down, X, L1, R1", "LCSFOG", CheatIconType.WEATHER_RAIN, "Mobile / PSP"),
        CheatEntry("lcs_fast_clock", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.WORLD, "Faster Clock", "PSP/Mobile: L1, L1, Left, L1, L1, Right, Circle, X", "LCSCLOCK", CheatIconType.TIME_FAST, "Mobile / PSP"),
        CheatEntry("lcs_slow_mo", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.WORLD, "Slow Motion", "PSP/Mobile: R1, Triangle, X, R1, Square, Circle, Left, Right", "LCSSLOW", CheatIconType.TIME_SLOW, "Mobile / PSP"),
        CheatEntry("lcs_riot", GameTitle.LIBERTY_CITY_STORIES, CheatCategory.WORLD, "Pedestrian Riot", "PSP/Mobile: L1, L1, R1, L1, L1, R1, Left, Square", "LCSRIOT", CheatIconType.EXPLOSION, "Mobile / PSP"),
      )

    // 5. GTA: Vice City Stories (PSP / Mobile Emulator Presets — 24 cheats)
    val vcsCheats: List<CheatEntry> =
      listOf(
        CheatEntry("vcs_health", GameTitle.VICE_CITY_STORIES, CheatCategory.PLAYER, "Full Health", "PSP: Up, Down, Left, Right, Circle, Circle, L1, R1", "VCSHEALTH", CheatIconType.HEALTH, "PSP / Mobile"),
        CheatEntry("vcs_armor", GameTitle.VICE_CITY_STORIES, CheatCategory.PLAYER, "Full Armor", "PSP: Up, Down, Left, Right, Square, Square, L1, R1", "VCSARMOR", CheatIconType.ARMOR, "PSP / Mobile"),
        CheatEntry("vcs_money", GameTitle.VICE_CITY_STORIES, CheatCategory.PLAYER, "+$250,000 Cash", "PSP: Up, Down, Left, Right, X, X, L1, R1", "VCSCASH", CheatIconType.MONEY, "PSP / Mobile"),
        CheatEntry("vcs_suicide", GameTitle.VICE_CITY_STORIES, CheatCategory.PLAYER, "Commit Suicide", "PSP: Right, Right, Circle, Circle, L1, R1, Down, X", "VCSWASTED", CheatIconType.EXPLOSION, "PSP / Mobile"),
        CheatEntry("vcs_magnet", GameTitle.VICE_CITY_STORIES, CheatCategory.PLAYER, "Attract Peds / Guys", "PSP: Down, Up, Right, L1, L1, Square, Up, L1", "VCSMAGNET", CheatIconType.HEALTH, "PSP / Mobile"),
        CheatEntry("vcs_weapons1", GameTitle.VICE_CITY_STORIES, CheatCategory.WEAPONS, "Weapons Pack 1", "PSP: Left, Right, X, Up, Down, Square, Left, Right", "VCSWEAPONS1", CheatIconType.WEAPONS, "PSP / Mobile"),
        CheatEntry("vcs_weapons2", GameTitle.VICE_CITY_STORIES, CheatCategory.WEAPONS, "Weapons Pack 2", "PSP: Left, Right, Square, Up, Down, Triangle, Left, Right", "VCSWEAPONS2", CheatIconType.WEAPONS, "PSP / Mobile"),
        CheatEntry("vcs_weapons3", GameTitle.VICE_CITY_STORIES, CheatCategory.WEAPONS, "Weapons Pack 3", "PSP: Left, Right, Triangle, Up, Down, Circle, Left, Right", "VCSWEAPONS3", CheatIconType.WEAPONS, "PSP / Mobile"),
        CheatEntry("vcs_wanted_clear", GameTitle.VICE_CITY_STORIES, CheatCategory.WANTED, "Clear Wanted Level", "PSP: Up, Right, Triangle, Triangle, Down, Left, X, X", "VCSNOCOPS", CheatIconType.POLICE_DOWN, "PSP / Mobile"),
        CheatEntry("vcs_wanted_up", GameTitle.VICE_CITY_STORIES, CheatCategory.WANTED, "Raise Wanted Level", "PSP: Up, Right, Square, Square, Down, Left, Circle, Circle", "VCSMORECOPS", CheatIconType.POLICE_UP, "PSP / Mobile"),
        CheatEntry("vcs_never_wanted", GameTitle.VICE_CITY_STORIES, CheatCategory.WANTED, "Never Wanted", "PSP: Up, Right, Triangle, Triangle, Down, Left, Circle, Circle", "VCSFREE", CheatIconType.POLICE_DOWN, "PSP / Mobile"),
        CheatEntry("vcs_tank", GameTitle.VICE_CITY_STORIES, CheatCategory.VEHICLES, "Spawn Rhino Tank", "PSP: Up, L1, Down, R1, Left, L1, Right, R1", "VCSTANK", CheatIconType.TANK, "PSP / Mobile"),
        CheatEntry("vcs_trash", GameTitle.VICE_CITY_STORIES, CheatCategory.VEHICLES, "Spawn Trashmaster", "PSP: Down, Up, Right, Triangle, L1, Triangle, L1, Triangle", "VCSTRASH", CheatIconType.TANK, "PSP / Mobile"),
        CheatEntry("vcs_bang", GameTitle.VICE_CITY_STORIES, CheatCategory.VEHICLES, "Destroy All Cars", "PSP: L1, R1, R1, Left, Right, Square, Down, R1", "VCSBANG", CheatIconType.EXPLOSION, "PSP / Mobile"),
        CheatEntry("vcs_traction", GameTitle.VICE_CITY_STORIES, CheatCategory.VEHICLES, "Perfect Traction", "PSP: Down, Left, Up, L1, R1, Triangle, Circle, X", "VCSGRIP", CheatIconType.HANDLING, "PSP / Mobile"),
        CheatEntry("vcs_chrome", GameTitle.VICE_CITY_STORIES, CheatCategory.VEHICLES, "Chrome Cars", "PSP: Right, Up, Left, Down, Triangle, Triangle, L1, R1", "VCSCHROME", CheatIconType.HANDLING, "PSP / Mobile"),
        CheatEntry("vcs_black", GameTitle.VICE_CITY_STORIES, CheatCategory.VEHICLES, "Black Cars", "PSP: L1, R1, L1, R1, Left, Circle, Up, X", "VCSBLACK", CheatIconType.HANDLING, "PSP / Mobile"),
        CheatEntry("vcs_sunny", GameTitle.VICE_CITY_STORIES, CheatCategory.WORLD, "Sunny Weather", "PSP: Left, Down, R1, L1, Right, Up, Left, Circle", "VCSSUNNY", CheatIconType.WEATHER_SUN, "PSP / Mobile"),
        CheatEntry("vcs_clear", GameTitle.VICE_CITY_STORIES, CheatCategory.WORLD, "Clear Weather", "PSP: Left, Down, R1, L1, Right, Up, Left, X", "VCSCLEAR", CheatIconType.WEATHER_SUN, "PSP / Mobile"),
        CheatEntry("vcs_rain", GameTitle.VICE_CITY_STORIES, CheatCategory.WORLD, "Rainy Weather", "PSP: Left, Down, L1, R1, Right, Up, Left, Triangle", "VCSRAIN", CheatIconType.WEATHER_RAIN, "PSP / Mobile"),
        CheatEntry("vcs_fog", GameTitle.VICE_CITY_STORIES, CheatCategory.WORLD, "Foggy Weather", "PSP: Left, Down, Triangle, X, Right, Up, Left, L1", "VCSFOG", CheatIconType.WEATHER_RAIN, "PSP / Mobile"),
        CheatEntry("vcs_fast_clock", GameTitle.VICE_CITY_STORIES, CheatCategory.WORLD, "Faster Clock", "PSP: R1, L1, L1, Down, Up, X, Down, L1", "VCSCLOCK", CheatIconType.TIME_FAST, "PSP / Mobile"),
        CheatEntry("vcs_slow_mo", GameTitle.VICE_CITY_STORIES, CheatCategory.WORLD, "Slow Motion", "PSP: Left, Left, Circle, Circle, Down, Up, Triangle, X", "VCSSLOW", CheatIconType.TIME_SLOW, "PSP / Mobile"),
        CheatEntry("vcs_riot", GameTitle.VICE_CITY_STORIES, CheatCategory.WORLD, "Pedestrian Riot", "PSP: R1, L1, L1, Down, Left, Circle, Down, L1", "VCSRIOT", CheatIconType.EXPLOSION, "PSP / Mobile"),
      )

    // 6. GTA: Chinatown Wars (Android / DS / PSP Replay Board Codes — 17 cheats)
    val chinatownWarsCheats: List<CheatEntry> =
      listOf(
        CheatEntry("cw_health", GameTitle.CHINATOWN_WARS, CheatCategory.PLAYER, "Full Health", "Restores Huang Lee's health to 100%", "LIFEUP", CheatIconType.HEALTH, "Replay / Mobile"),
        CheatEntry("cw_armor", GameTitle.CHINATOWN_WARS, CheatCategory.PLAYER, "Full Armor", "Grants full protective body armor", "SHELLY", CheatIconType.ARMOR, "Replay / Mobile"),
        CheatEntry("cw_cash", GameTitle.CHINATOWN_WARS, CheatCategory.PLAYER, "+$10,000 Cash", "Adds $10,000 to Huang's balance", "CASHIN", CheatIconType.MONEY, "Replay / Mobile"),
        CheatEntry("cw_weapons1", GameTitle.CHINATOWN_WARS, CheatCategory.WEAPONS, "Weapons Tier 1", "Grenade, Nightstick, Pistol, Minigun, Assault, SMG", "LOADOA", CheatIconType.WEAPONS, "Replay / Mobile"),
        CheatEntry("cw_weapons2", GameTitle.CHINATOWN_WARS, CheatCategory.WEAPONS, "Weapons Tier 2", "Molotov, Taser, Dual Pistols, Flamethrower, Carbine", "LOADOB", CheatIconType.WEAPONS, "Replay / Mobile"),
        CheatEntry("cw_weapons3", GameTitle.CHINATOWN_WARS, CheatCategory.WEAPONS, "Weapons Tier 3", "Mine, Chainsaw, Revolver, Flamethrower, Carbine", "LOADOC", CheatIconType.WEAPONS, "Replay / Mobile"),
        CheatEntry("cw_weapons4", GameTitle.CHINATOWN_WARS, CheatCategory.WEAPONS, "Weapons Tier 4", "Flashbang, Bat, Pistol, RPG, Carbine, Shotgun", "LOADOD", CheatIconType.WEAPONS, "Replay / Mobile"),
        CheatEntry("cw_boomcan", GameTitle.CHINATOWN_WARS, CheatCategory.WEAPONS, "Explosive Pistol", "Turns Desert Eagle / pistols into explosive rounds", "BOOMCAN", CheatIconType.EXPLOSION, "Replay / Mobile"),
        CheatEntry("cw_copout", GameTitle.CHINATOWN_WARS, CheatCategory.WANTED, "Lower Wanted Level", "Reduces police wanted rating by 1 star", "COPOUT", CheatIconType.POLICE_DOWN, "Replay / Mobile"),
        CheatEntry("cw_copin", GameTitle.CHINATOWN_WARS, CheatCategory.WANTED, "Raise Wanted Level", "Increases police wanted rating by 1 star", "COPIN", CheatIconType.POLICE_UP, "Replay / Mobile"),
        CheatEntry("cw_sunny", GameTitle.CHINATOWN_WARS, CheatCategory.WORLD, "Extra Sunny Weather", "Clears sky to intense bright sunlight", "TEMPTR", CheatIconType.WEATHER_SUN, "Replay / Mobile"),
        CheatEntry("cw_shiny", GameTitle.CHINATOWN_WARS, CheatCategory.WORLD, "Nice Clear Weather", "Switches weather to clear daylight", "SHINY", CheatIconType.WEATHER_SUN, "Replay / Mobile"),
        CheatEntry("cw_cloudy", GameTitle.CHINATOWN_WARS, CheatCategory.WORLD, "Cloudy Weather", "Overcast Liberty City sky", "CLOUDY", CheatIconType.WEATHER_RAIN, "Replay / Mobile"),
        CheatEntry("cw_rainy", GameTitle.CHINATOWN_WARS, CheatCategory.WORLD, "Rainy Weather", "Heavy rainstorm across city", "RAINY", CheatIconType.WEATHER_RAIN, "Replay / Mobile"),
        CheatEntry("cw_drizzle", GameTitle.CHINATOWN_WARS, CheatCategory.WORLD, "Drizzle / Storm", "Light rain & storm clouds", "DRIZZLE", CheatIconType.WEATHER_RAIN, "Replay / Mobile"),
        CheatEntry("cw_foggy", GameTitle.CHINATOWN_WARS, CheatCategory.WORLD, "Foggy Weather", "Dense street fog", "FOGGY", CheatIconType.WEATHER_RAIN, "Replay / Mobile"),
        CheatEntry("cw_hurricn", GameTitle.CHINATOWN_WARS, CheatCategory.WORLD, "Hurricane Weather", "Extreme storm wind and heavy rain", "HURRICN", CheatIconType.WEATHER_RAIN, "Replay / Mobile"),
      )

    // 7. GTA V (PC / Cloud Play / Remote Keyboard Codes — 23 cheats)
    val gtaVCheats: List<CheatEntry> =
      listOf(
        CheatEntry("gtav_turtle", GameTitle.GTA_V, CheatCategory.PLAYER, "Max Health & Armor", "Restores 100% health, armor & vehicle health", "TURTLE", CheatIconType.HEALTH, "PC / Cloud Play"),
        CheatEntry("gtav_invincible", GameTitle.GTA_V, CheatCategory.PLAYER, "Invincibility (5 Min)", "5 minutes of complete invulnerability", "PAINKILLER", CheatIconType.ARMOR, "PC / Cloud Play"),
        CheatEntry("gtav_ability", GameTitle.GTA_V, CheatCategory.PLAYER, "Recharge Special Ability", "Instantly refills character special meter", "POWERUP", CheatIconType.POWER, "PC / Cloud Play"),
        CheatEntry("gtav_run", GameTitle.GTA_V, CheatCategory.PLAYER, "Fast Run", "Boosts sprinting speed", "CATCHME", CheatIconType.TIME_FAST, "PC / Cloud Play"),
        CheatEntry("gtav_swim", GameTitle.GTA_V, CheatCategory.PLAYER, "Fast Swim", "Boosts underwater swimming speed", "GOTGILLS", CheatIconType.WATER_CAR, "PC / Cloud Play"),
        CheatEntry("gtav_jump", GameTitle.GTA_V, CheatCategory.PLAYER, "Super Jump", "Massive leaping height", "HOPTOIT", CheatIconType.POWER, "PC / Cloud Play"),
        CheatEntry("gtav_punch", GameTitle.GTA_V, CheatCategory.PLAYER, "Explosive Melee", "Melees detonate on impact", "HOTHANDS", CheatIconType.EXPLOSION, "PC / Cloud Play"),
        CheatEntry("gtav_weapons", GameTitle.GTA_V, CheatCategory.WEAPONS, "Give All Weapons", "Grants full GTA V arsenal & ammo", "TOOLUP", CheatIconType.WEAPONS, "PC / Cloud Play"),
        CheatEntry("gtav_fire_ammo", GameTitle.GTA_V, CheatCategory.WEAPONS, "Flaming Bullets", "Shots ignite targets on hit", "INCENDIARY", CheatIconType.WEAPONS, "PC / Cloud Play"),
        CheatEntry("gtav_deadeye", GameTitle.GTA_V, CheatCategory.WEAPONS, "Slow-Mo Aiming", "Slows time while aiming weapons", "DEADEYE", CheatIconType.TIME_SLOW, "PC / Cloud Play"),
        CheatEntry("gtav_lower_wanted", GameTitle.GTA_V, CheatCategory.WANTED, "Lower Wanted Level", "Reduces police wanted stars by 1", "LAWYERUP", CheatIconType.POLICE_DOWN, "PC / Cloud Play"),
        CheatEntry("gtav_raise_wanted", GameTitle.GTA_V, CheatCategory.WANTED, "Raise Wanted Level", "Adds 1 star to police wanted level", "FUGITIVE", CheatIconType.POLICE_UP, "PC / Cloud Play"),
        CheatEntry("gtav_buzzard", GameTitle.GTA_V, CheatCategory.VEHICLES, "Spawn Buzzard Chopper", "Spawns armed Buzzard attack helicopter", "BUZZOFF", CheatIconType.JET, "PC / Cloud Play"),
        CheatEntry("gtav_comet", GameTitle.GTA_V, CheatCategory.VEHICLES, "Spawn Comet Sports Car", "Spawns Pfister Comet coupe", "COMET", CheatIconType.FLYING_CAR, "PC / Cloud Play"),
        CheatEntry("gtav_rapidgt", GameTitle.GTA_V, CheatCategory.VEHICLES, "Spawn Rapid GT", "Spawns Dewbauchee Rapid GT", "RAPIDGT", CheatIconType.FLYING_CAR, "PC / Cloud Play"),
        CheatEntry("gtav_trash", GameTitle.GTA_V, CheatCategory.VEHICLES, "Spawn Trashmaster", "Spawns heavy garbage truck", "TRASHED", CheatIconType.TANK, "PC / Cloud Play"),
        CheatEntry("gtav_stunt", GameTitle.GTA_V, CheatCategory.VEHICLES, "Spawn Stunt Plane", "Spawns Mallard stunt airplane", "BARNSTORM", CheatIconType.JET, "PC / Cloud Play"),
        CheatEntry("gtav_parachute", GameTitle.GTA_V, CheatCategory.VEHICLES, "Give Parachute", "Equips parachute pack", "SKYDIVE", CheatIconType.JETPACK, "PC / Cloud Play"),
        CheatEntry("gtav_skyfall", GameTitle.GTA_V, CheatCategory.WORLD, "Skyfall (Freefall)", "Launches character high into the sky", "SKYFALL", CheatIconType.JETPACK, "PC / Cloud Play"),
        CheatEntry("gtav_moon", GameTitle.GTA_V, CheatCategory.WORLD, "Moon Gravity", "Low-gravity vehicle & jump physics", "FLOATER", CheatIconType.FLYING_CAR, "PC / Cloud Play"),
        CheatEntry("gtav_slide", GameTitle.GTA_V, CheatCategory.WORLD, "Slippery Cars", "Lowers tire friction for drifting", "SNOWDAY", CheatIconType.HANDLING, "PC / Cloud Play"),
        CheatEntry("gtav_weather", GameTitle.GTA_V, CheatCategory.WORLD, "Cycle Weather", "Cycles sun, clouds, rain & snow", "MAKEITRAIN", CheatIconType.WEATHER_RAIN, "PC / Cloud Play"),
        CheatEntry("gtav_slowmo", GameTitle.GTA_V, CheatCategory.WORLD, "Slow Motion", "Slows down world gameplay", "SLOWMO", CheatIconType.TIME_SLOW, "PC / Cloud Play"),
      )
  }
}
