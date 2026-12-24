package com.unciv.models.ruleset.unique

import com.unciv.Constants
import com.unciv.models.ruleset.RejectionReasonType
import com.unciv.models.ruleset.validation.RulesetErrorSeverity
import com.unciv.models.ruleset.validation.RulesetValidator
import com.unciv.models.ruleset.validation.Suppression
import com.unciv.models.translations.getPlaceholderParameters
import com.unciv.models.translations.getPlaceholderText
import com.unciv.ui.audio.MusicTrackChooserFlags
import yairm210.purity.annotations.Readonly

// I didn't put this in a companion object because APPARENTLY doing that means you can't use it in the init function.
private val numberRegex = Regex("\\d+$") // Any number of trailing digits

private const val ADDITIVE_BONUS_EXPLANATION = "Multiple bonuses stack additively: +50% + +50% = +100%"
private const val MULTIPLICATIVE_BONUS_EXPLANATION = "Multiple bonuses stack multiplicatively: +50% + +50% = x1.5 * x1.5 = +125%"
private const val RELIGIOUS_STRENGTH_EXPLANATION = "Read from the beliefs of the state religion of the unit's owner that apply with its holy city (CvUnit::GetGenericMeleeStrengthModifier, " +
    "V:CvUnit.cpp:16471-16507), for a land unit fighting a unit of a major civilization; the battle tile is the defender's. Only with the ModConstants `religiousCombatLikeVp`."
private const val NUCLEAR_EXCLUSION_EXPLANATION = "Does not apply to units destroyed by nuclear explosions, which do not count as combat defeats."
private val CHOOSE_MUSIC_DOCSTRING get() = (
    """Parameters are unchecked, strings not matching existing tracks or flags are ignored.
    |See [Context-sensitive music](Images-and-Audio.md#context-sensitive-music-overview)
    |The first parameter is the track name prefix, e.g. a Civilization name or "this civ".
    |The second parameter is a list of zero or more suffixes, comma-separated, used to specify a "mood", like Peace, War, Ambient etc. First track that matches wins.
    |The third parameter is a list of zero or more flags: """ + MusicTrackChooserFlags.entries.joinToString(postfix = ".") { it.name }
    ).trimMargin()


enum class UniqueType(
    val text: String,
    vararg targets: UniqueTarget,
    val flags: Set<UniqueFlag> = emptySet(),
    val docDescription: String? = null
) {

    //////////////////////////////////////// region 01 GLOBAL UNIQUES ////////////////////////////////////////

    KeepConqueredBuildings("Conquered cities keep their buildings", UniqueTarget.Global,
        docDescription = "The recipient keeps eligible buildings without a survival roll (V:CvPlayer.cpp:4627-4649). " +
            "Only read with the ModConstants `keepConqueredBuildingsLikeVp`."),

    // region Stat providing uniques

    // Used for *global* bonuses and improvement/terrain bonuses
    Stats("[stats]", UniqueTarget.Global, UniqueTarget.Improvement, UniqueTarget.Terrain),
    // Used for city-wide bonuses
    StatsPerCity("[stats] [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),

    StatsFromSpecialist("[stats] from every specialist [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    StatsFromNamedSpecialist("[stats] from every [specialist] [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "Adds the stats only for the named specialist in matching cities"),
    StatsPerPopulation("[stats] per [positiveAmount] population [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    StatsPerPopulationProportional("[stats] per [positiveAmount] population proportionally [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    StatsPerEmpirePopulationProportional("[stats] per [positiveAmount] citizens in the empire proportionally [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    StatsPerReligionWithFollowers("[stats] for each major religion with followers in the city [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "Counts the religions of which at least one citizen of the city is a follower, pantheons not included. Whole numbers of the stats only, as in the original (CvCity::GetYieldPerReligionTimes100)"),
    StatsPerPolicies("[stats] per [positiveAmount] social policies adopted", UniqueTarget.Global, docDescription = "Only works for civ-wide stats"),
    StatsPerStat("[stats] per every [positiveAmount] [civWideStat]", UniqueTarget.Global),

    StatsFromCitiesOnSpecificTiles("[stats] in cities on [terrainFilter] tiles", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    StatsFromBuildings("[stats] from all [buildingFilter] buildings", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    StatsFromTiles("[stats] from [tileFilter] tiles [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    StatsFromTilesWithout("[stats] from [tileFilter] tiles without [tileFilter] [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    // This is a doozy
    StatsFromObject("[stats] from every [tileFilter/specialist/buildingFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    GreatScientistDiscoveryScience("[relativeAmount]% Science from Great Scientist discoveries", UniqueTarget.Global,
        docDescription = "Applies to the Great Scientist's one-time Science from discovering technology, not to its birth rate"),
    StatsFromTradeRoute("[stats] from each Trade Route", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    FlatTourism("[relativeAmount] Tourism [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "Added to the tourism of the city before the percentages, see ModConstants and the unique `[relativeAmount]% Tourism [cityFilter]`"),
    FlatTourismFromFaithBuildings("[relativeAmount] Tourism from every building that can only be bought with [stat] [cityFilter]", UniqueTarget.FounderBelief,
        docDescription = "Read from the founder beliefs of the majority religion of each city, not of the founder of the religion. " +
            "Added to the tourism of the city before the percentages, like `[relativeAmount] Tourism [cityFilter]`. " +
            "A building counts if it is in the city, cannot be built, and some belief of the ruleset lets you buy it with the stat (CvCityBuildings::GetNumBuildingsFromFaith)"),
    TourismPercent("[relativeAmount]% Tourism [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "All such bonuses of a city are added up and applied to its tourism, if the sum is positive"),
    TourismPercentUnlessBlocked("[relativeAmount]% Tourism [cityFilter] unless the target has a [buildingName]", UniqueTarget.Global,
        docDescription = "As `[relativeAmount]% Tourism [cityFilter]`, but a civilization with the building does not get this part of the tourism"),
    GreatWorksTourismPercent("[relativeAmount]% Tourism from Great Works [cityFilter]", UniqueTarget.Global,
        docDescription = "The tourism that the Great Works of the city make, which is `greatWorkBaseTourism` in ModConstants for each, is increased by the sum of these. Theming bonuses are not included"),
    TourismFromGreatWorks("[amount] Tourism from each Great Work [cityFilter]", UniqueTarget.Global,
        docDescription = "Added to `greatWorkBaseTourism` of ModConstants for each Great Work of the matching cities, before the `% Tourism from Great Works`"),
    LandmarksTourismPercent("[positiveAmount]% of the Culture from wonders, natural wonders and improved tiles becomes Tourism [cityFilter]", UniqueTarget.Global,
        docDescription = "Counts the culture of the world wonders of the city, and of its worked natural wonder and improved tiles"),
    TourismTowardsPercent("[relativeAmount]% Tourism towards civilizations with [tourismRelation]", UniqueTarget.Global,
        docDescription = "Added to the modifier of the tourism of this civilization towards another, which the original reads from the capital. " +
            "For `Common Enemies` the amount is given for every other civilization that both are at war with"),
    HistoricEventTourismTurns("[positiveAmount] turns of yields as tourism for historic events", UniqueTarget.Global,
        docDescription = "With the ModConstants `historicEventsLikeVp`, the amounts of all such uniques are added up (the original's `EventTourism` of buildings and policies). " +
            "A Great Person born, a new era or a world wonder built then gives tourism towards every civilization met: a fifth of the culture plus the tourism of that many " +
            "turns (the last 10 turns scaled to them, plus instant yields on average), divided by 15 for a Great Person, 10 for an era, 5 for a wonder (`GetHistoricEventTourism`)"),
    GoldenAgeTourismTurns("[positiveAmount] turns of yields as tourism for golden ages", UniqueTarget.Global,
        docDescription = "With the ModConstants `historicEventDispatchLikeVp`, as `[positiveAmount] turns of yields as tourism for historic events` for a golden age " +
            "that starts or becomes longer, divided by 5; it counts as a historic event when the turns are positive (the original's `GoldenAgeTourism` of policies)"),
    LandTradeRouteTourismTurns("[positiveAmount] turns of yields as tourism for completed land trade routes", UniqueTarget.Global,
        docDescription = "With the ModConstants `historicEventDispatchLikeVp`, the uniques of the city a land trade route to a major civilization started in " +
            "(`<in this city>` for those of a building alone) give tourism when the route ends: a fifteenth of the yields of that many turns towards the civilization " +
            "of its destination, a third of that towards those it has met; it counts as a historic event when the tourism is positive (the original's `FinishLandTRTourism`)"),
    SeaTradeRouteTourismTurns("[positiveAmount] turns of yields as tourism for completed sea trade routes", UniqueTarget.Global,
        docDescription = "As `[positiveAmount] turns of yields as tourism for completed land trade routes` for sea trade routes (the original's `FinishSeaTRTourism`)"),
    CityStateTradeRouteTourismTurns("[positiveAmount] turns of yields as tourism for completed trade routes to City-States", UniqueTarget.Global,
        docDescription = "With the ModConstants `historicEventDispatchLikeVp`, as `[positiveAmount] turns of yields as tourism for historic events` for a trade route " +
            "to a City-State that ends, divided by 5; it counts as a historic event when the turns are positive (the original's `EventTourismCS` of policies)"),
    ReligionSpreadTourismTurns("[positiveAmount] turns of yields as tourism for religion spread", UniqueTarget.Global,
        docDescription = "With the ModConstants `historicEventDispatchLikeVp`, as `[positiveAmount] turns of yields as tourism for historic events` for a city " +
            "adopting the religion of our holy city for the first time while it is our state religion, divided by 15; it counts as a historic event when " +
            "the tourism is positive (the original's `ReligionSpreadTourism` of traits)"),
    ArchaeologicalDigTourismTurns("[positiveAmount] turns of yields as tourism for archaeological digs", UniqueTarget.Global,
        docDescription = "With the ModConstants `historicEventDispatchLikeVp`, as `[positiveAmount] turns of yields as tourism for historic events` for what " +
            "to do with the finds of a dig chosen, divided by 10; it counts as a historic event when the turns are positive (the original's " +
            "`ArchaeologicalDigTourism` of policies)"),
    GreatWorkWltkdTurns("Each new Great Work gives all cities [positiveAmount] turns of We Love The King Day", UniqueTarget.Global,
        docDescription = "With the ModConstants `greatWorkWltkdLikeVp`: a work created by a Great Person, a building or a dig adds these turns, " +
            "times the game speed's production cost, to the We Love The King Day of every city, which starts it where there is none " +
            "(the original's `GreatWorkWLTKD` of traits, with `CITY_RESOURCE_WLTKD_TURNS` / 3 = 6)"),
    DomesticTradeRouteTourism("Domestic trade routes give tourism for completed trade routes", UniqueTarget.Global,
        docDescription = "With the ModConstants `historicEventDispatchLikeVp`, a domestic trade route that ends gives the tourism of " +
            "`[positiveAmount] turns of yields as tourism for completed land trade routes` (or sea) as well, a third of it towards each civilization met " +
            "(the original's `InternalTRTourism` of policies)"),
    HistoricEventGreatPersonPoints("Each historic event gives the capital [positiveAmount]% of the points needed for a random Great Person", UniqueTarget.Global,
        docDescription = "With the ModConstants `historicEventsLikeVp`, each historic event that counts gives the capital that percent of the points it needs " +
            "for the Great Person of one specialist, chosen at random; one whose Great Works have a free slot is twice as likely (the original's `EventGP` of traits)"),
    StatsPerEraSinceDig("[stats] for every era since the site of this improvement was formed", UniqueTarget.Improvement,
        docDescription = "Counts the eras the civilization has gone through since the era of what happened on this tile, see archaeology. Nothing if it is the same era or the tile has no history"),
    StatsFromGreatWorks("[stats] from each Great Work", UniqueTarget.Global,
        docDescription = "Added to the culture a city gets from each of its Great Works (see `greatWorkBaseCulture` in ModConstants), in every city of the civilization"),
    StatsFromGreatWorkType("[stats] from each [greatWorkType] Great Work [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "The stats once for each Great Work of that type that is in a building of the matching city (the original's `Building_GreatWorkYieldChanges`, `Policy_ArtYieldChanges` and the like, " +
            "CvCityBuildings::GetYieldFromGreatWorksTimes100). Added to the base stats of the city, before the percentages, like `[stats] from each Great Work`"),
    CapitalStatsPerEmpirePopulation("Capital's [stats] per [positiveAmount] citizens in the empire", UniqueTarget.Global,
        docDescription = "In the capital only: the stats for every full second-number citizens that live in all cities of the civilization, puppets included " +
            "(the original's `Policy_CapitalYieldPerPopChangeEmpire`, CvPlot::calculateYield: the empire's population times the yield per citizen, in whole numbers). Added to the base stats before the percentages"),
    ProcessYieldPercent("[relativeAmount]% yield from processes [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "While a matching city makes Gold, Science, Culture, Faith or Food instead of a building or a unit, it converts this many percentage points more of its production " +
            "than the 25% the conversion starts at (`Building_YieldFromProcessModifier` added to `Process_ProductionYields`, CvCity::GetBaseYieldRateFromProcessTimes100). " +
            "It does not name the stat: it improves whichever process the city is running"),
    StatPercentAddedToStat("[relativeAmount]% of [stat] [cityFilter] added to [stat]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "The first stat of a matching city, as the sources add it up before any percentage bonus, times the percentage, is added to the second stat after the percentage bonuses " +
            "(the original's `Building_YieldFromYieldPercent`, CvCity::UpdateCityYieldFromYield, GetTotalYieldFromYieldTimes100). It is not itself changed or fed back"),
    ThemingBonusPercent("[relativeAmount]% Theming bonuses [cityFilter]", UniqueTarget.Global,
        docDescription = "Every such unique multiplies the theming bonuses of the matching cities by 100% plus its amount, one after the other; with the " +
            "ModConstants `greatWorkThemingLikeVp` the amounts are added up and the bonus is truncated once"),
    UnitGoldMaintenancePercent("[relativeAmount]% unit gold maintenance", UniqueTarget.Global,
        docDescription = "Percentage points that are added up over all such uniques and applied to the total gold maintenance of the units of the civilization, after the exponent and before the handicap of the difficulty"),
    TechKnownByAnyCivResearchSpeed("[relativeAmount]% research of technologies known by any civilization", UniqueTarget.Global,
        docDescription = "Added up over all such uniques: multiplies the research speed of a technology that any other living civilization already knows by 100% plus the sum (Scholars in Residence)"),
    WorldCongressDelegates("[amount] World Congress Delegates", UniqueTarget.Global,
        docDescription = "Delegates the civilization gets in every session of the World Congress, in addition to those of the era"),
    WorldCongressDelegatesPerReligionCities("1 World Congress Delegate for every [positiveAmount] cities following our religion", UniqueTarget.Global,
        docDescription = "Vox Populi's `Buildings.FaithToVotes` (V:CvPlayer.cpp:23636-23665, 24527-24599). The cities that follow the civilization's religion are counted in the whole world. " +
            "Each such unique gives the count times 100 divided by the amount, in whole hundredths; the sum over all of them is floored once, so two uniques of 10 and 15 cities give 3 delegates, not 2. " +
            "Only with the ModConstants `leagueDelegatesLikeVp`; cached at the start of the civilization's own turn. A civilization without a religion gets nothing"),
    WorldCongressDelegatesPerFriendships("[positiveAmount] World Congress Delegates for every 2 Declarations of Friendship we have", UniqueTarget.Global,
        docDescription = "Vox Populi's `Buildings.DoFToVotes` (V:CvPlayer.cpp:23696-23725): half the number of declarations of friendship, rounded down, times the amount. " +
            "Only with the ModConstants `leagueDelegatesLikeVp`; cached at the start of the civilization's own turn, so a new friendship counts from the next"),
    WorldCongressDelegatesPerCapitals("[positiveAmount] World Congress Delegates for every original capital of another civilization that we hold", UniqueTarget.Global,
        docDescription = "Vox Populi's `Buildings.CapitalsToVotes` (V:CvPlayer.cpp:23667-23694): the cities held that were founded as the capital of another major civilization. " +
            "Only with the ModConstants `leagueDelegatesLikeVp`; cached at the start of the civilization's own turn"),
    WorldCongressDelegatesPerDefensivePacts("[positiveAmount] World Congress Delegates for every Defensive Pact we have", UniqueTarget.Global,
        docDescription = "Vox Populi's `Buildings.DPToVotes` (V:CvPlayer.cpp:23756-23788; the vassals it adds are not built). Only with the ModConstants `leagueDelegatesLikeVp`; cached at the start of the civilization's own turn"),
    WorldCongressDelegatesPerGold("1 World Congress Delegate for every [positiveAmount] Gold per turn", UniqueTarget.Global,
        docDescription = "Vox Populi's `Buildings.VotesPerGPT` (V:CvVotingClasses.cpp:4230-4247, CvPlayer.cpp:16050-16052). The amounts of all such uniques are ADDED, then the gross gold per turn is divided by the sum once, " +
            "and the result is at most a quarter of the City-States originally in the game, but at least 1. Only with the ModConstants `leagueDelegatesLikeVp`; read live. The gross gold is the gold of the cities without the maintenance of their buildings, plus trade and the uniques, without the upkeep of units and roads"),
    WorldCongressDelegatesPerDiplomat("[positiveAmount] World Congress Delegates for every capital that hosts one of our diplomats", UniqueTarget.Tech,
        docDescription = "Vox Populi's `Technologies.ExtraVotesPerDiplomat` (V:CvTeam.cpp:8045, CvVotingClasses.cpp:4154-4166). The amounts of all researched technologies are ADDED. " +
            "Replaces the Brave New World rule that names Globalization in the code"),
    WorldCongressDelegatesPerImprovements("1 World Congress Delegate for every [positiveAmount] [improvementName] we own", UniqueTarget.FollowerBelief,
        docDescription = "Vox Populi's `Belief_VotePerXImprovementOwned` (Holy Land; V:CvBeliefClasses.cpp:4956-4974, CvPlayer.cpp:23818-23835). The fractions of all such uniques of the same improvement are " +
            "ADDED exactly (1/2 and 1/3 give 5/6), multiplied by the number owned, and truncated once"),
    AllowsWorldCongress("Allows the World Congress to be founded", UniqueTarget.Global,
        docDescription = "As long as some civilization has a technology or wonder with this unique, the World Congress meets (see Resolutions.json and the eras for its sessions)"),
    WorldCongressSession("World Congress sessions: every [positiveAmount] turns, [amount] delegates per civilization, [amount] for the host and [amount] per allied City-State", UniqueTarget.Era,
        docDescription = "Parameters of the sessions of the World Congress while this is the most advanced era that a civilization is in; later eras without this unique use the last one. " +
            "The interval is given for Standard game speed and is scaled by the speed of the game"),
    WorldCongressUnitedNations("The World Congress becomes the United Nations", UniqueTarget.Era,
        docDescription = "From this era on, the World Congress is called the United Nations and is the one that elects the World Leader"),
    ElectsWorldCongressHost("Elects the host of the World Congress", UniqueTarget.Resolution,
        docDescription = "Marks the resolution which the World Congress proposes itself to choose its host. The civilization with the most votes becomes the host"),
    ElectsWorldLeader("Elects the World Leader", UniqueTarget.Resolution,
        docDescription = "Marks the resolution which the World Congress proposes itself to choose the World Leader. A civilization that wins it wins the Diplomatic Victory"),
    ResolutionConflictsWith("Cannot be proposed while [resolution] is in effect or proposed", UniqueTarget.Resolution,
        docDescription = "Only with the ModConstants `leagueSessionRulesLikeVp`. The resolution cannot be proposed to be enacted while the named one is in effect or on the table, whatever the choice. " +
            "Vox Populi hard-codes these pairs by their effect (CvLeague::CanProposeEnact, V:CvVotingClasses.cpp:2909-3150: World War against the unit maintenance of Standing Army Tax, " +
            "Arts against Sciences Funding (only with MOD_BALANCE_VP), more against less tourism); here a ruleset lists them, and it is enough that ONE of the two names the other (the conflict works both ways, as VP's checks do). " +
            "Not VP's own form: a data form is this port's departure"),
    ResolutionConflictsWithSameChoice("Cannot be proposed while [resolution] is in effect or proposed for the same choice", UniqueTarget.Resolution,
        docDescription = "Only with the ModConstants `leagueSessionRulesLikeVp`. As `Cannot be proposed while [resolution] is in effect or proposed`, but only when the other one has the same choice " +
            "(Open Door against Sphere of Influence for the same City-State, V:CvVotingClasses.cpp:3025-3096)"),
    ResolutionNeedsInEffect("Can only be proposed while [resolution] is in effect", UniqueTarget.Resolution,
        docDescription = "Only with the ModConstants `leagueSessionRulesLikeVp`. The resolution is not valid, so it cannot be proposed and drops off the table, while the named one is not in effect. " +
            "Vox Populi: the diplomatic victory resolution needs the `TriggerResolution` of the United Nations session (World Ideology), `CvLeague::IsResolutionEffectsValid`, V:CvVotingClasses.cpp:3237-3270"),
    ResolutionProposerIsAllyOfChoice("Can only be proposed by the ally of the chosen civilization", UniqueTarget.Resolution,
        docDescription = "Only with the ModConstants `leagueSessionRulesLikeVp`. The proposer must be the ally of the civilization it chose (Sphere of Influence: the City-State's ally, " +
            "`CvLeague::CanProposeEnact`, V:CvVotingClasses.cpp:3054-3068)"),
    ResolutionOpensDoorOfCityState("Opens the door of the chosen City-State to every civilization", UniqueTarget.Resolution,
        docDescription = "Open Door (`bOpenDoor`, V:CvVotingClasses.cpp:1425-1440): when it is enacted every living major civilization meets the chosen City-State if it has not, and its influence " +
            "with it is SET to 40, up or down; the City-State can have no ally while the resolution is in effect, and has none after the enactment. When it is repealed, or stops being valid, the " +
            "City-State can have an ally again (V:1921-1927); the influence stays where it was. The resolution must have the proposerDecision CityState. Only with the ModConstants " +
            "`leagueSessionRulesLikeVp`"),
    ResolutionPutsCityStateInSphere("Puts the chosen City-State in the sphere of influence of the proposer", UniqueTarget.Resolution,
        docDescription = "Sphere of Influence (`bSphereOfInfluence`, V:CvVotingClasses.cpp:1442-1454): when it is enacted the City-State makes peace with the proposer and the proposer is its permanent ally, " +
            "whatever the influence. When it is repealed, or stops being valid, the permanent ally is gone (V:1928-1929). The resolution must have the proposerDecision CityState. " +
            "Only with the ModConstants `leagueSessionRulesLikeVp`"),
    StatsFromGlobalCitiesFollowingReligion("[stats] for each global city following this religion", UniqueTarget.FounderBelief),
    StatsFromGlobalFollowers("[stats] from every [positiveAmount] global followers [cityFilter]", UniqueTarget.FounderBelief),
    StatsFromGlobalCitiesFollowingReligionPer("[stats] from every [positiveAmount] global cities following this religion [cityFilter]", UniqueTarget.FounderBelief,
        docDescription = "Counts the cities of every civilization that have the religion of the founder as their majority religion and match the filter, " +
            "rounded down to a multiple of the amount, so that `[+1 Happiness] from every [2] global cities following this religion [in all cities]` gives 1 for 2 or 3 cities"),

    // Stat percentage boosts
    StatPercentBonus("[relativeAmount]% [stat]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = ADDITIVE_BONUS_EXPLANATION),
    StatPercentBonusCities("[relativeAmount]% [stat] [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = ADDITIVE_BONUS_EXPLANATION),
    StatPercentFromObject("[relativeAmount]% [stat] from every [tileFilter/buildingFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = ADDITIVE_BONUS_EXPLANATION),
    StatPercentFromObjectToResource("[positiveAmount]% of [stat] from every [improvementFilter/buildingFilter] in the city added to [resource]", UniqueTarget.Building),
    AllStatsPercentFromObject("[relativeAmount]% Yield from every [tileFilter/buildingFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = ADDITIVE_BONUS_EXPLANATION),
    StatPercentFromReligionFollowers("[relativeAmount]% [stat] from every follower, up to [relativeAmount]%", UniqueTarget.FollowerBelief, UniqueTarget.FounderBelief),
    BonusStatsFromCityStates("[relativeAmount]% [stat] from City-States", UniqueTarget.Global),
    StatPercentFromTradeRoutes("[relativeAmount]% [stat] from Trade Routes", UniqueTarget.Global),

    NullifiesStat("Nullifies [stat] [cityFilter]", UniqueTarget.Global),
    NullifiesGrowth("Nullifies Growth [cityFilter]", UniqueTarget.Global),

    PercentProductionBuildings("[relativeAmount]% Production when constructing [buildingFilter] buildings [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = ADDITIVE_BONUS_EXPLANATION),
    PercentProductionUnits("[relativeAmount]% Production when constructing [baseUnitFilter] units [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = ADDITIVE_BONUS_EXPLANATION),
    PercentProductionWonders("[relativeAmount]% Production when constructing [buildingFilter] wonders [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = ADDITIVE_BONUS_EXPLANATION),
    PercentProductionBuildingsInCapital("[relativeAmount]% Production towards any buildings that already exist in the Capital", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    PercentYieldFromPillaging("[relativeAmount]% Yield from pillaging tiles", UniqueTarget.Global, UniqueTarget.Unit),
    PercentHealthFromPillaging("[relativeAmount]% Health from pillaging tiles", UniqueTarget.Global, UniqueTarget.Unit),
    
    // endregion Stat providing uniques

    // region City-State related uniques

    CityStateMilitaryUnits("Provides military units every ≈[positiveAmount] turns", UniqueTarget.CityState),
    CityStateUniqueLuxury("Provides a unique luxury", UniqueTarget.CityState), // No conditional support as of yet

    // Todo: Lowercase the 'U' of 'Units' in this unique
    CityStateGiftedUnitsStartWithXp("Military Units gifted from City-States start with [positiveAmount] XP", UniqueTarget.Global),
    CityStateMoreGiftedUnits("Militaristic City-States grant units [positiveAmount] times as fast when you are at war with a common nation", UniqueTarget.Global),

    CityStateGoldGiftsProvideMoreInfluence("Gifts of Gold to City-States generate [relativeAmount]% more Influence", UniqueTarget.Global),
    
    
    CityStateCanBeBoughtForGold("Can spend Gold to annex or puppet a City-State that has been your Ally for [nonNegativeAmount] turns", UniqueTarget.Global),
    CityStateTerritoryAlwaysFriendly("City-State territory always counts as friendly territory", UniqueTarget.Global),

    CityStateCanGiftGreatPeople("Allied City-States will occasionally gift Great People", UniqueTarget.Global),  // used in Policy
    CityStateInfluenceDegradation("[relativeAmount]% City-State Influence degradation", UniqueTarget.Global),
    PoliciesNeededForWondersFewer("Wonders need 1 fewer adopted Policy for every [positiveAmount] allied City-States", UniqueTarget.Global,
        docDescription = "Lowers the number of adopted policies that `Requires [positiveAmount] adopted Policies` asks for by the allied City-States over this number (the original's " +
            "`Policies.XCSAlliesLowersPolicyNeedWonders`, CvPlayer::canConstruct, V:CvPlayer.cpp:14585-14595). The amounts of several uniques are added, as the original adds the policies' columns"),
    PoliciesNeededForTechWondersOneFewer("Wonders that need a technology need 1 fewer adopted Policy", UniqueTarget.Global, UniqueTarget.FounderBelief,
        docDescription = "Lowers by 1 the number of adopted policies that `Requires [positiveAmount] adopted Policies` asks for, for a building with a required technology; " +
            "several of these still lower it by 1 (the original's `Beliefs.ReducePolicyRequirements`, CvPlayer::canConstruct, V:CvPlayer.cpp:14622-14641)"),
    IncreasedCityStateQuestRewards("City-State quest rewards are increased by [relativeAmount]%", UniqueTarget.Global,
        docDescription = "Adds this percentage to the modifier of the rewards of City-State quests (the original's `Policies.IncreasedQuestRewards`, CvMinorCivAI::GetQuestRewardModifier, " +
            "V:CvMinorCivAI.cpp:4949-4975). Only with `cityStateQuestsLikeVp`"),
    CityStateInfluencePerGiftedUnit("[amount] Influence per turn with City-States for each of their military units we gifted", UniqueTarget.Global,
        docDescription = "Only with the ModConstants `cityStateInfluenceLikeVp`: the original's `Traits.MinorInfluencePerGiftedUnit` (Germany, CvMinorCivAI::GetFriendshipChangePerTurnTimes100, " +
            "V:CvMinorCivAI.cpp:10401, 10426-10437), added to the change of each turn for each living military unit of the City-State that we gave it"),
    MilitaryUnitGiftExtraInfluence("[amount] additional Influence with military unit gifts to City-States", UniqueTarget.Global,
        docDescription = "Only with the ModConstants `cityStateInfluenceLikeVp`: the original's `Policies.MilitaryUnitGiftExtraInfluence` (V:CvMinorCivAI.cpp:15520-15524), added to the " +
            "influence of a gift of a military unit. `Gain [amount] Influence with a [baseUnitFilter] gift to a City-State` is Brave New World's total instead"),
    CityStateAllyRestingPointAtWar("Resting point for Influence with City-States we are the Ally of is increased by [amount] while we are at war", UniqueTarget.Global,
        docDescription = "Only with the ModConstants `cityStateInfluenceLikeVp`: the original's `Policies.MinimumAllyInfluenceIncreaseAtWar` (CvMinorCivAI::GetFriendshipAnchorWithMajor, " +
            "V:CvMinorCivAI.cpp:10701-10704), added to the resting point of the ally of a city-state while the civilization is at war with anyone"),
    CityStateRestingPoint("Resting point for Influence with City-States is increased by [amount]", UniqueTarget.Global),
    CityStateInfluenceWithTradeRoute("[amount] Influence per turn with City-States we have a trade route with", UniqueTarget.Global,
        docDescription = "Added to the per-turn influence change with each City-State that is connected to us by a trade route in either direction, " +
            "scaled by the gold gift modifier of the game speed. Unlike the normal recovery, it is not capped at the resting point."),

    CityStateStatPercent("Allied City-States provide [stat] equal to [relativeAmount]% of what they produce for themselves", UniqueTarget.Global),
    CityStateResources("[relativeAmount]% resources gifted by City-States",  UniqueTarget.Global),
    CityStateLuxuryHappiness("[relativeAmount]% Happiness from luxury resources gifted by City-States", UniqueTarget.Global),
    CityStateInfluenceRecoversTwiceNormalRate("City-State Influence recovers at twice the normal rate", UniqueTarget.Global),
    CityStateInfluenceGainWhenAfraid("Gain [positiveAmount] Influence per turn with City-States you could demand tribute from", UniqueTarget.Global),
    CityStateEasilyIntimidatedByForce("Units are [relativeAmount]% more effective at intimidating City-States", UniqueTarget.Global),
    BullyMilitaryStrengthModifier("[relativeAmount]% military strength when demanding tribute from City-States", UniqueTarget.Global,
        docDescription = "Only with the ModConstants `cityStateBullyLikeVp`: the original's `Traits.CSBullyMilitaryStrengthModifier` (the Zulu, 50), added to both military parts of the score " +
            "of a demand for tribute (V:CvMinorCivAI.cpp:14108-14111, 14155-14158)"),
    IgnoresBullyPenalties("Demanding tribute ignores the penalties of the allies and protectors of City-States", UniqueTarget.Global,
        docDescription = "Only with the ModConstants `cityStateBullyLikeVp`: the original's `Traits.IgnoreBullyPenalties` (the Zulu, V:CvMinorCivAI.cpp:14306)"),
    CanBullyFriendlyCityStates("Tribute demands cost no Influence and do not break our Pledges to Protect", UniqueTarget.Global,
        docDescription = "Only with the ModConstants `cityStateBullyLikeVp`: the original's `Policies.CanBullyFriendlyCS` (V:CvMinorCivAI.cpp:15033-15045)"),
    BullyGlobalInfluenceShift("Demanding tribute raises our Influence with that City-State by [positiveAmount]% and lowers the Influence of every other civilization by the same percentage", UniqueTarget.Global,
        docDescription = "Only with the ModConstants `cityStateBullyLikeVp`: the original's `Policies.BullyGlobalCSInfluenceShift` (V:CvMinorCivAI.cpp:14674-14730). The percentages are of " +
            "the influence each civilization has; the demand then costs our influence nothing"),
    // endregion

    /////// region Other global uniques

    /// Growth
    GrowthPercentBonus("[relativeAmount]% growth [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    CarryOverFood("[amount]% Food is carried over after population increases [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = ADDITIVE_BONUS_EXPLANATION),
    FoodConsumptionByPopulation("[relativeAmount]% Food consumption by [populationFilter] [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    
    /// Happiness
    UnhappinessFromCitiesPercentage("[relativeAmount]% unhappiness from the number of cities", UniqueTarget.Global),
    // Todo: capitalization of 'Unhappiness' -> 'unhappiness'
    UnhappinessFromPopulationTypePercentageChange("[relativeAmount]% Unhappiness from [populationFilter] [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    BonusHappinessFromLuxury("[amount] Happiness from each type of luxury resource", UniqueTarget.Global),
    // Todo: capitalization of 'happiness' -> 'Happiness'
    RetainHappinessFromLuxury("Retain [relativeAmount]% of the happiness from a luxury after the last copy has been traded away", UniqueTarget.Global),
    // Todo: capitalization of 'happiness' -> 'Happiness'
    ExcessHappinessToGlobalStat("[relativeAmount]% of excess happiness converted to [stat]", UniqueTarget.Global),

    /// Per-city needs, only with the ModConstants `cityNeedsLikeVp`
    NeedReduction("Reduces [need] by [positiveAmount] [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "Takes that many unhappy citizens off the need in the matching cities, which can not fall below 0 (the original's `DistressFlatReduction`, `PovertyFlatReduction`, " +
            "`IlliteracyFlatReduction`, `BoredomFlatReduction` and `ReligiousUnrestFlatReduction`, with their `Global` variants for `in all cities`). Several add up. " +
            "Distress is the unhappiness of a city's food and production, Poverty of its gold, Illiteracy of its science, Boredom of its culture, Religious Unrest of its religious minorities. " +
            "Only with the ModConstants `cityNeedsLikeVp`"),
    EmpireSizeNeedReduction("Reduces the empire size need modifier by [positiveAmount] [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "Takes percent points off the rise of every need of the matching cities that the cities and the citizens of the empire cause. It does not go below 0 " +
            "or above that rise (the original's `EmpireSizeModifierReduction` and `EmpireSizeModifierReductionGlobal`, which hold negative numbers). Several add up. " +
            "Only with the ModConstants `cityNeedsLikeVp`"),
    NoUnhappinessFromSpecialists("The first [positiveAmount] specialists cause no unhappiness [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "In the matching cities that many specialists cost no unhappiness (the original's `NoUnhappfromXSpecialists`, `...Global` and `...Capital`). Several add up. " +
            "Only with the ModConstants `cityNeedsLikeVp`"),
    HappinessFromSpecialists("[amount] Happiness from the first [positiveAmount] specialists [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "Local happiness of the matching cities: the first number for each of their first specialists, as many as the second number (the original's `HappfromXSpecialists`, one happiness per specialist). " +
            "Only with the ModConstants `cityNeedsLikeVp`"),
    HappinessPerCitizens("[amount] Happiness per [positiveAmount] citizens [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "Local happiness of the matching cities: amount x citizens / the second number, rounded towards 0 (the original's `HappinessPerXPopulation` and `HappinessPerXPopulationGlobal`). " +
            "Only with the ModConstants `cityNeedsLikeVp`"),
    HappinessPerGreatWorks("[amount] Happiness per [positiveAmount] Great Works [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "Local happiness of the matching cities: amount for every second-number Great Works in the city (the original's `HappinessPerXGreatWorks`). " +
            "Only with the ModConstants `cityNeedsLikeVp`"),
    HappinessPerTradeRoute("[amount] Happiness per active trade route [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "Local happiness of the matching cities: amount for each trade route that starts in the city (the original's `HappinessPerActiveTradeRoute`). " +
            "Only with the ModConstants `cityNeedsLikeVp`"),
    GoldenAgePointsFromHappinessPercent("[relativeAmount]% golden age points from happiness", UniqueTarget.Global,
        docDescription = "The golden age points a civilization makes each turn from its cities' happiness over unhappiness (their positive deltas) grow by this percentage " +
            "(the original's `GAPFromHappinessModifier`). Several add up. Only with the ModConstants `cityNeedsLikeVp`"),

    /// Unit Production
    CannotBuildUnits("Cannot build [baseUnitFilter] units", UniqueTarget.Global),
    EnablesConstructionOfSpaceshipParts("Enables construction of Spaceship parts", UniqueTarget.Global),

    /// Buying units/buildings
    // There is potential to merge these
    
    BuyUnitsIncreasingCost("May buy [baseUnitFilter] units for [nonNegativeAmount] [stat] [cityFilter] at an increasing price ([amount])", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    BuyBuildingsIncreasingCost("May buy [buildingFilter] buildings for [nonNegativeAmount] [stat] [cityFilter] at an increasing price ([amount])", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    BuyUnitsForAmountStat("May buy [baseUnitFilter] units for [nonNegativeAmount] [stat] [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    BuyBuildingsForAmountStat("May buy [buildingFilter] buildings for [nonNegativeAmount] [stat] [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    BuyUnitsWithStat("May buy [baseUnitFilter] units with [stat] [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    BuyBuildingsWithStat("May buy [buildingFilter] buildings with [stat] [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    BuyUnitsByProductionCost("May buy [baseUnitFilter] units with [stat] for [nonNegativeAmount] times their normal Production cost", UniqueTarget.FollowerBelief, UniqueTarget.Global),
    BuyBuildingsByProductionCost("May buy [buildingFilter] buildings with [stat] for [nonNegativeAmount] times their normal Production cost", UniqueTarget.FollowerBelief, UniqueTarget.Global),
    BuyItemsDiscount("[stat] cost of purchasing items in cities [relativeAmount]%", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),
    BuyBuildingsDiscount("[stat] cost of purchasing [buildingFilter] buildings [relativeAmount]%", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),
    BuyUnitsDiscount("[stat] cost of purchasing [baseUnitFilter] units [relativeAmount]%", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),

    /// Production to Stat conversion
    EnablesStatProduction("Enables conversion of city production to [stat]", UniqueTarget.Global),
    ProductionToStatConversionBonus("Production to [stat] conversion in cities changed by [relativeAmount]%", UniqueTarget.Global),

    /// Improvements
    // Should be replaced with moddable improvements when roads become moddable
    RoadMovementSpeed("Improves movement speed on roads",UniqueTarget.Global),
    RoadsConnectAcrossRivers("Roads connect tiles across rivers", UniqueTarget.Global),
    RoadMaintenance("[relativeAmount]% maintenance on road & railroads", UniqueTarget.Global,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),
    NoImprovementMaintenanceInSpecificTiles("No Maintenance costs for improvements in [tileFilter] tiles", UniqueTarget.Global),
    SpecificImprovementTime("[relativeAmount]% construction time for [improvementFilter] improvements", UniqueTarget.Global, UniqueTarget.Unit),
    ImprovementTimeIncrease("Can build [improvementFilter] improvements at a [relativeAmount]% rate", UniqueTarget.Global, UniqueTarget.Unit),
    UniqueLuxuriesInNewAreas("[positiveAmount] unique Luxury resources appear under the first [amount] cities founded in different foreign landmasses", UniqueTarget.Global),
    SarcophagusSitesNearNewCities("[positiveAmount] antiquity sites with a sarcophagus appear near each of the first [positiveAmount] cities founded", UniqueTarget.Global,
        docDescription = "With the ModConstants `archaeologyChoicesLikeVp`: sites of `archaeologySiteResource` whose finds are of the artifact class " +
            "`Sarcophagus` and of our civilization, on our tiles in the work range of the new city first, then on our other tiles, then on tiles in its " +
            "range that no one owns, preferring tiles without a history; they appear also after archaeology has begun and are not counted among the " +
            "sites that appear then (the original's `Trait_FreeResourceFirstXCities` with `RESOURCE_ARTIFACTS`)"),

    /// Building Maintenance
    GainFreeBuildings("Gain a free [buildingName] [cityFilter]", UniqueTarget.Global, UniqueTarget.Triggerable,
        docDescription = "Free buildings CANNOT be self-removing - this leads to an endless loop of trying to add the building"),
    BuildingMaintenance("[relativeAmount]% maintenance cost for [buildingFilter] buildings [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),
    RemoveBuilding("Remove [buildingFilter] [cityFilter]", UniqueTarget.Global, UniqueTarget.Triggerable),
    OneTimeSellBuilding("Sell [buildingFilter] buildings [cityFilter]", UniqueTarget.Global, UniqueTarget.Triggerable),

    GoldenAgePointsPerTurn("[relativeAmount] Golden Age points per turn [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "Added to the golden age meter at the end of each turn for every matching city (the original's YIELD_GOLDEN_AGE_POINTS as a city yield, " +
            "CvPlayer::GetGoldenAgePointsFromCitiesTimes100). With `<for every [countable]>` it covers the per-specialist, per-building and per-improvement rows"),

    /// Border growth
    BorderCulture("[relativeAmount] border culture [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    BorderCultureFromTiles("[relativeAmount] border culture from [tileFilter] tiles [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    BorderCulturePercent("[relativeAmount]% border culture [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    BorderGrowthPercentage("[relativeAmount]% Culture cost of natural border growth [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),
    TileCostPercentage("[relativeAmount]% Gold cost of acquiring tiles [cityFilter]", UniqueTarget.FollowerBelief, UniqueTarget.Global,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),
    ExtraTerritoryOnFounding("[nonNegativeAmount] additional tiles claimed when founding a city", UniqueTarget.Global),

    /// Policy Cost
    LessPolicyCostFromCities("Each city founded increases culture cost of policies [relativeAmount]% less than normal", UniqueTarget.Global),
    LessPolicyCost("[relativeAmount]% Culture cost of adopting new Policies", UniqueTarget.Global,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),

    /// Tech Cost
    LessTechCostFromCities("Each city founded increases Science cost of Technologies [relativeAmount]% less than normal", UniqueTarget.Global),
    LessTechCost("[relativeAmount]% Science cost of researching new Technologies", UniqueTarget.Global,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),
    TechnologyFromConqueringCity("Gain the cheapest researchable Technology known by the city's owner when conquering a city for the first time", UniqueTarget.Global),

    /// Natural Wonders
    StatsFromNaturalWonders("[stats] for every known Natural Wonder", UniqueTarget.Global),
    StatBonusWhenDiscoveringNaturalWonder("[stats] for discovering a Natural Wonder (bonus enhanced to [stats] if first to discover it)", UniqueTarget.Global),

    /// Trade routes
    TradeRouteSlots("[relativeAmount] Trade Route slots", UniqueTarget.Global),
    TradeRouteSlotsPercent("[relativeAmount]% Trade Route slots", UniqueTarget.Global,
        docDescription = "The sum of all [TradeRouteSlots] is multiplied by 100% plus all of these, and rounded down"),
    TradeRouteRange("[relativeAmount] range for [tradeRouteFilter] trade routes", UniqueTarget.Global,
        docDescription = "Added to the base range of the trade unit, before [TradeRouteRangePercent]. Only the filters `Land` and `Water` are meaningful"),
    TradeRouteRangePercent("[relativeAmount]% range for [tradeRouteFilter] trade routes", UniqueTarget.Global,
        docDescription = "Counts for routes starting in the city this takes effect in (use `<in this city>` for buildings). Only the filters `Land` and `Water` are meaningful"),
    TradeRouteGold("[relativeAmount] Gold on [tradeRouteFilter] trade routes", UniqueTarget.Global,
        docDescription = "Added to the gold an international route brings its origin city, before the bonus for sea or rivers is applied. As a building effect use `<in this city>`, which makes it count for routes starting in that city only"),
    TradeRouteGoldForOrigin("[relativeAmount] Gold on incoming [tradeRouteFilter] trade routes for their origin", UniqueTarget.Global,
        docDescription = "Added to the gold the origin of an international route gets when it ends in the city this takes effect in (use `<in this city>` for buildings). Buildings count only for routes between major civilizations"),
    TradeRouteGoldForDestination("[relativeAmount] Gold from incoming [tradeRouteFilter] trade routes", UniqueTarget.Global,
        docDescription = "Added to the gold the destination of an international route gets, when it ends in the city this takes effect in (use `<in this city>` for buildings). Buildings count only for routes between major civilizations"),
    TradeRouteResourceGoldPercent("[relativeAmount]% Gold from resource diversity on trade routes", UniqueTarget.Global,
        docDescription = "A route gets gold for each luxury or strategic resource that only one of its two cities has. Applies to the city the route starts in"),
    DomesticTradeRouteYieldPercent("[relativeAmount]% yields from trade routes within your civilization", UniqueTarget.Global),
    // The shapes of Vox Populi's trade route and monopoly tables (phaseE/vp-trade-plan.md 4.3). Types only: the rules that read them come with the slices T1-T4 of that plan
    // (`parity/vp-resources`, `-monopolies`, `-trade-yields`, `-trade-rules`), until then nothing reads them and no ruleset uses them. The corporation shapes of the
    // plan (founding a corporation, franchises and their yields) are not here: the owner decided against corporations for now (D22, O1)
    StatsPerTradeRouteOfCity("[stats] for each trade route that starts in this city", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "Added to the city for every trade route of its owner that starts in it and every route that ends in it, counted as the original's " +
            "`Belief_YieldPerActiveTR` does (V:CvBeliefClasses.cpp:4332-4350 with CvPlayerTrade::GetNumberOfTradeRoutesCity, V:CvTradeClasses.cpp:4723-4730: the routes from the city " +
            "and the routes to it, of any civilization, so a route between two of the civilization's cities counts for both). Nothing reads it in a ruleset that does not use it"),
    StatsOnTradeRouteDomain("[stats] on [tradeRouteFilter] trade routes", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "Added to the yield of a trade route that matches the filter, for the stat it names, before the route's modifiers (Vox Populi's `Belief_TradeRouteYieldChange`, " +
            "`Policy_TradeRouteYieldChange`, `Trait_TradeRouteYieldChange`, V:CvTradeClasses.cpp:3232-3270): the unique of the city the route starts in. Gold, culture and science " +
            "for an international route, food and production for a domestic one; with the modifier `<for every [Era scaler]>` it grows with the era. " +
            "Only read with `tradeRouteModelLikeVp`"),
    InternationalTradeRouteYieldPercent("[relativeAmount]% yields from international trade routes", UniqueTarget.Global,
        docDescription = "Added to the modifier of the yields of the civilization's international trade routes, for the origin (Vox Populi's `Policies.TradeRouteYieldModifier`, " +
            "POLICYMOD_TRADE_MODIFIER, V:CvTradeClasses.cpp:3705-3707). Only read with `tradeRouteModelLikeVp`"),
    NoTradeRouteProximityPenalty("No proximity penalty on trade routes", UniqueTarget.Global,
        docDescription = "The routes of the civilization and the routes to it are not made less valuable the shorter they are than the longest route possible (Vox Populi's " +
            "`Traits.NoTradeRouteProximityPenalty`, Morocco's `TRAIT_GATEWAY_AFRICA`, V:CvTradeClasses.cpp:3372-3418). Only read with `tradeRouteModelLikeVp`"),
    NoTradeRouteDestinationRestriction("No destination restriction on trade routes", UniqueTarget.Global,
        docDescription = "With `tradeRouteModelLikeVp` a civilization may send only one international trade route to a city; the routes of the civilization with this unique, " +
            "and the routes to its cities, are not restricted (Vox Populi's `Traits.NoTradeRouteDestinationRestriction`, Venice, V:CvTradeClasses.cpp:665-685)"),
    StatsPerExportedLuxury("[stats] for each luxury resource exported", UniqueTarget.Global,
        docDescription = "Added to the civilization's yields every turn for each kind of luxury resource that it sells in a deal (`Trait_YieldFromExport`, Netherlands, " +
            "V:CvPlayer.cpp:18078-18130); Vox Populi multiplies it by the era, so use the modifier `<for every [Era scaler]>`"),
    StatsPerImportedLuxury("[stats] for each luxury resource imported", UniqueTarget.Global,
        docDescription = "Added to the civilization's yields every turn for each kind of luxury resource that it gets from a deal, from allied City-States or from a siphon " +
            "(`Trait_YieldFromImport`, V:CvPlayer.cpp:18078-18130); use the modifier `<for every [Era scaler]>` for the era"),
    ResourceQuantityPercent("[relativeAmount]% quantity of [resource]", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = "Changes the number of copies of the resource that the civilization owns, in the cities that follow the belief (a follower belief) or everywhere (global), " +
            "as the original's `Belief_ResourceQuantityModifiers` do (V:CvPlayer.cpp:38843-38865; there the modifier is the amount times the number of cities that follow the belief, " +
            "at most 25, on the whole supply: here each city has its own amount on the copies it gives)"),
    MonopolyFlatBonus("[relativeAmount] to the flat bonus of each monopoly", UniqueTarget.Global,
        docDescription = "Added to every flat yield, happiness or tile bonus that a global monopoly of the civilization gives (the original's `MonopolyModFlat`)"),
    MonopolyPercentBonus("[relativeAmount]% to the percentage bonus of each monopoly", UniqueTarget.Global,
        docDescription = "Added to every percentage that a global monopoly of the civilization gives (the original's `MonopolyModPercent`): to the percentage bonuses to a stat of a city and to the golden age length"),
    CityStateResourcesCountForMonopolies("City-State resources count towards monopolies", UniqueTarget.Global,
        docDescription = "The copies of a resource that allied City-States give the civilization are owned copies when its monopolies are counted " +
            "(the original's `CSResourcesCountForMonopolies`)"),
    StatsPerGlobalMonopoly("[stats] [cityFilter] for every global monopoly", UniqueTarget.Global,
        docDescription = "Added to the matching cities once for each global monopoly the civilization has (the original's `Building_YieldChangesPerMonopoly`, " +
            "`Policy_CityYieldPerMonopoly`)"),

    /// Great Persons
    GreatPersonPointPercentage("[relativeAmount]% Great Person generation [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    PercentGoldFromTradeMissions("[relativeAmount]% Gold from Great Merchant trade missions", UniqueTarget.Global, UniqueTarget.Unit),
    CanConductDiplomaticMission("Can undertake a diplomatic mission with City-State", UniqueTarget.Unit,
        docDescription = "Only with the ModConstants `diplomaticMissionsLikeVp`: the unit can do the action 'Conduct Diplomatic Mission' in the territory of a City-State it is not at war with " +
            "(CvUnit::canTrade, V:CvUnit.cpp:11990-12022, which asks for a gold blast or a mission influence). It is used up, and gives the City-State influence as in " +
            "[com.unciv.logic.civilization.diplomacy.DiplomaticMission.influence]"),
    InfluenceFromDiplomaticMissions("[amount] Influence from diplomatic missions", UniqueTarget.Promotion, UniqueTarget.Unit,
        docDescription = "The base influence of a diplomatic mission (the original's `UnitPromotions.DiploMissionInfluence`, summed over the unit's promotions: Emissary 40, Envoy 50, Diplomat 60, " +
            "Ambassador 70, Great Diplomat 100, the free promotions of buildings 10-15). Only with the ModConstants `diplomaticMissionsLikeVp`"),
    InfluenceFromDiplomaticMissionsOfCity("[amount] Influence from diplomatic missions of units from this city", UniqueTarget.Building,
        docDescription = "Added to the mission of a unit whose origin city has the building (`Buildings.DiplomatInfluenceBoost`, CvCity::GetDiplomatInfluenceBoost; the Wat 10). " +
            "Only with the ModConstants `diplomaticMissionsLikeVp`"),
    InfluenceFromDiplomaticMissionsPerEra("[amount] Influence from diplomatic missions for every era", UniqueTarget.Unit,
        docDescription = "Added once per era number of the owner (`Units.NumInfPerEra`: Great Diplomat 15, Tadodaho 15), before the percentages. Only with the ModConstants `diplomaticMissionsLikeVp`"),
    PercentInfluenceFromDiplomaticMissions("[relativeAmount]% Influence from diplomatic missions", UniqueTarget.Unit, UniqueTarget.Promotion, UniqueTarget.Global,
        docDescription = "On a unit or a promotion: `UnitPromotions.TradeMissionInfluenceModifier`; on a policy or other global source: `Policies.MissionInfluenceModifier` (Foreign Service 10). " +
            "Each is its own multiplication, rounded down. Only with the ModConstants `diplomaticMissionsLikeVp`"),
    RestingPointChangeFromDiplomaticMission("[amount] to the resting point of the influence of the City-State, for the civilization of the unit, from its diplomatic mission", UniqueTarget.Unit,
        docDescription = "`Units.RestingPointChange` (Tadodaho 45), added to the resting point of the civilization's influence with the City-State where the mission is done " +
            "(`DiplomacyManager.restingPointChange`, V:CvUnit.cpp:12094-12098). Only with the ModConstants `diplomaticMissionsLikeVp` and `cityStateInfluenceLikeVp`, which reads it"),
    GreatDiplomatLowersOthersInfluence("Lowers the influence of every other civilization that knows the City-State by as much as it gives, with its diplomatic mission", UniqueTarget.Unit,
        docDescription = "The Great Diplomat (`Units.NumInfPerEra` above 0 under `MOD_BALANCE_VP`, V:CvUnit.cpp:12086 and 12101-12179): the influence of the mission is taken from each other major civilization " +
            "that has met the City-State, and their ally status is updated after ours has risen. Only with the ModConstants `diplomaticMissionsLikeVp`"),
    GreatGeneralProvidesDoubleCombatBonus("Great General provides double combat bonus", UniqueTarget.Unit, UniqueTarget.Global),
    // This should probably support conditionals, e.g. <after discovering [tech]>
    MayanGainGreatPerson("Receive a free Great Person at the end of every [comment] (every 394 years), after researching [tech]. Each bonus person can only be chosen once.", UniqueTarget.Global),
    MayanCalendarDisplay("Once The Long Count activates, the year on the world screen displays as the traditional Mayan Long Count.", UniqueTarget.Global),

    /// Unit Maintenance & Supply
    BaseUnitSupply("[amount] Unit Supply", UniqueTarget.Global),
    UnitSupplyPerPop("[amount] Unit Supply per [positiveAmount] population [cityFilter]", UniqueTarget.Global),
    UnitSupplyPerCity("[amount] Unit Supply per city", UniqueTarget.Global),
    FreeUnits("[amount] units cost no maintenance", UniqueTarget.Global),
    UnitsInCitiesNoMaintenance("Units in cities cost no Maintenance", UniqueTarget.Global),
    UsesUnitSupply("Uses unit supply", UniqueTarget.Unit,
        docDescription = "Marks a non-military unit as one that counts against the civilization's unit supply, as the original's MilitarySupport does for " +
            "the Caravan, the Cargo Ship and the Work Boat. Units with a combat strength use supply without it; the other civilians never do."),
    // ---- (P6/M6) unit supply like Vox Populi ----
    /** VP 5.4.8 CvUnit::isNoSupply (UnitPromotions.NoSupply, Units.NoSupply, CvUnit::changeNoSupply): the unit, or a promotion it has, takes no unit supply. */
    NoUnitSupply("Does not use unit supply", UniqueTarget.Unit,
        docDescription = "The unit does not count against the civilization's unit supply, whether the unit type or one of its promotions has it (CvUnit::isNoSupply). " +
            "Conditionals are not evaluated. Only read with the ModConstants switch `unitSupplyLikeVp`."),
    /** VP 5.4.8 CvPlayer::DoGreatPersonExpended (V:CvPlayer.cpp:28895-28899): Units.SupplyCapBoost (0 on every unit in 5.4.8) + the unit's MilitaryCapChange (PROMOTION_MILITARY_TRADITION, 1) */
    UnitSupplyWhenExpended("Grants [amount] Unit Supply when expended", UniqueTarget.Unit,
        docDescription = "Expending this unit (consuming it: a Citadel, a Great Person's action) adds that many units to the civilization's supply for good, as the original's " +
            "`MilitaryCapChange` of a Great General's free promotion does. Several add up. Conditionals are not evaluated. " +
            "Only with the ModConstants `unitSupplyLikeVp` and `unitSupplyExpendedGreatPeopleLikeVp`"),
    /** VP 5.4.8 Buildings.CitySupplyFlat, CvCity::processBuilding (V:CvCity.cpp:13657), CvCity::getCitySupplyFlat (V:CvCity.cpp:19060-19064), read at V:CvPlayer.cpp:17152 */
    UnitSupplyInCity("[amount] Unit Supply in this city", UniqueTarget.Building,
        docDescription = "The city gives that many more units of supply, as if the difficulty's supply per city were that much higher in this city alone: it is divided by the technology " +
            "divisor of the cities' supply and by the empire size divisor with the rest, and a puppet gives its share of it (the original's `CitySupplyFlat`). Several add up. " +
            "Only with the ModConstants `unitSupplyLikeVp` and `unitSupplyBuildingsLikeVp`"),
    /** VP 5.4.8 Buildings.CitySupplyModifier, CvCity::processBuilding (V:CvCity.cpp:13656), CvCity::getCitySupplyModifier (V:CvCity.cpp:19047-19051), read at V:CvPlayer.cpp:17206 */
    UnitSupplyPercentFromCitizens("[amount]% Unit Supply from the citizens of this city", UniqueTarget.Building,
        docDescription = "Percent points added to the share of this city's citizens that count as supply, next to the difficulty's population percent: with 20% from the difficulty and " +
            "+10 here the city's citizens give 30% of their number (the original's `CitySupplyModifier`). Several add up. " +
            "Only with the ModConstants `unitSupplyLikeVp` and `unitSupplyBuildingsLikeVp`"),
    /** VP 5.4.8 Buildings.CitySupplyModifierGlobal, CvPlayer::processBuilding (V:CvPlayer.cpp:16086, ChangeExtraSupplyPerPopulation), read at V:CvPlayer.cpp:17199 */
    UnitSupplyPercentFromAllCitizens("[amount]% Unit Supply from the citizens of all cities", UniqueTarget.Global,
        docDescription = "Percent points added to the share of the citizens of every city of the civilization that count as supply, next to the difficulty's population percent " +
            "(the original's `CitySupplyModifierGlobal`, which the player keeps as ExtraSupplyPerPopulation). Several add up. " +
            "Only with the ModConstants `unitSupplyLikeVp` and `unitSupplyBuildingsLikeVp`"),
    /** VP 5.4.8 Policies.WarWearinessModifier (CvPlayer::processPolicies, V:CvPlayer.cpp:43976) and Traits.WarWearinessModifier, read at V:CvPlayer.cpp:37014 and :37055 */
    WarWearinessModifier("[amount]% less war weariness", UniqueTarget.Global,
        docDescription = "The war weariness percent of the civilization is reduced by this many percent of itself (at most 100 in all), as the original's `WarWearinessModifier` of a policy " +
            "or a trait does. Several add up. Conditionals are not evaluated. Only with the ModConstants `warWearinessLikeVp`"),
    /** VP 5.4.8 Traits.EnemyWarWearinessModifier, read at V:CvPlayer.cpp:36690 and :36987 */
    EnemyWarWearinessModifier("Enemies gain [amount]% more war weariness from our war damage", UniqueTarget.Global,
        docDescription = "The war weariness that war damage done by this civilization (and a turn of war against it) causes its enemies is raised by this many percent, as the original's " +
            "`EnemyWarWearinessModifier` of a trait does. Several add up. Conditionals are not evaluated. Only with the ModConstants `warWearinessLikeVp`"),

    // Units entering Tiles
    // ToDo: make per unit and use unit filters? "Enables embarkation <for [land] units>"
    LandUnitEmbarkation("Enables embarkation for land units", UniqueTarget.Global),
    UnitsMayEnterOcean("Enables [mapUnitFilter] units to enter ocean tiles", UniqueTarget.Global),
    LandUnitsCrossTerrainAfterUnitGained("Land units may cross [terrainName] tiles after the first [baseUnitFilter] is earned", UniqueTarget.Global),
    EnemyUnitsSpendExtraMovement("Enemy [mapUnitFilter] units must spend [positiveAmount] extra movement points when inside your territory", UniqueTarget.Global),

    /// Unit Abilities

    UnitStartingExperience("New [baseUnitFilter] units start with [amount] XP [cityFilter]", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    UnitStartingPromotions("All newly-trained [baseUnitFilter] units [cityFilter] receive the [promotion] promotion", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    // Todo: Lowercase the 'U' of 'Units' in this unique
    CityHealingUnits("[mapUnitFilter] Units adjacent to this city heal [amount] HP per turn when healing", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    
    // change the XP cost for a relative amount %
    XPForPromotionModifier("[relativeAmount]% XP required for promotions",UniqueTarget.Global,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),

    /// City Strength
    BetterDefensiveBuildings("[relativeAmount]% City Strength from defensive buildings", UniqueTarget.Global,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),
    CityStrengthMultiplier("[relativeAmount]% City Strength", UniqueTarget.Global,
        docDescription = "Multiplies the base, population, technology, garrison and building part of the strength of all your cities, " +
            "before the terrain bonus and the additive combat modifiers are added. $MULTIPLICATIVE_BONUS_EXPLANATION"),
    StrengthForCities("[relativeAmount]% Strength for cities", UniqueTarget.Global, UniqueTarget.FollowerBelief,
        docDescription = ADDITIVE_BONUS_EXPLANATION),

    /// Resource production & consumption
    ConsumesResources("Consumes [amount] [resource]", UniqueTarget.Improvement, UniqueTarget.Building, UniqueTarget.Unit),
    ProvidesResources("Provides [amount] [resource]", UniqueTarget.Global, UniqueTarget.Improvement, UniqueTarget.FollowerBelief),
    //todo should these two be merged to avoid the confusion?
    /** @see UnitActionStockpileCost */
    CostsResources("Costs [amount] [stockpiledResource]", UniqueTarget.Improvement, UniqueTarget.Building, UniqueTarget.Unit,
        docDescription = "These resources are removed *when work begins* on the construction. " +
                "Do not confuse with \"costs [amount] [stockpiledResource]\" (lowercase 'c'), the Unit Action Modifier.",
        flags = setOf(UniqueFlag.AcceptsSpeedModifier)),

    PercentResourceProduction("[relativeAmount]% [resourceFilter] resource production", UniqueTarget.Global),

    /// Diplomacy
    EnablesEmbassies("Enables establishment of embassies", UniqueTarget.Global),
    RequiresEmbassiesForDiplomacy("Requires establishing embassies to conduct advanced diplomacy", UniqueTarget.Global),

    /// Agreements
    EnablesOpenBorders("Enables Open Borders agreements", UniqueTarget.Global),
    // Should the 'R' in 'Research agreements' be capitalized?
    EnablesResearchAgreements("Enables Research agreements", UniqueTarget.Global),
    ScienceFromResearchAgreements("Science gained from research agreements [relativeAmount]%", UniqueTarget.Global),
    EnablesDefensivePacts("Enables Defensive Pacts", UniqueTarget.Global),
    GreatPersonBoostWithFriendship("When declaring friendship, both parties gain a [relativeAmount]% boost to great person generation", UniqueTarget.Global),

    /// City State Influence
    OtherCivsCityStateRelationsDegradeFaster("Influence of all other civilizations with all city-states degrades [relativeAmount]% faster", UniqueTarget.Global),
    GainInfluenceWithUnitGiftToCityState("Gain [amount] Influence with a [baseUnitFilter] gift to a City-State", UniqueTarget.Global),
    RestingPointOfCityStatesFollowingReligionChange("Resting point for Influence with City-States following this religion [amount]", UniqueTarget.Global),

    /// Barbarian Encampments, Pillaging them & Converting Units
    NotifiedOfBarbarianEncampments("Notified of new Barbarian encampments", UniqueTarget.Global),
    GoldFromEncampmentsAndCities("Receive [relativeAmount]% Gold from Barbarian encampments and pillaging Cities", UniqueTarget.Global),
    GainFromEncampment("When conquering an encampment, earn [amount] Gold and recruit a Barbarian unit", UniqueTarget.Global),
    GainFromDefeatingUnit("When defeating a [mapUnitFilter] unit, earn [amount] Gold and recruit it", UniqueTarget.Global),
    ConvertAdjacentBarbarians("[mapUnitFilter] units convert adjacent Barbarian units", UniqueTarget.FounderBelief,
        docDescription = "When such a unit of the founder of the religion moves next to a Barbarian unit, or a Barbarian unit moves next to it, " +
            "the Barbarian unit (the best defender of its tile) joins the founder, with no movement left. " +
            "A Barbarian camp under it is cleared, without the gold (CvBeliefHelpers::ConvertBarbarianUnit)"),

    /// Religion
    DisablesReligion("Starting in this era disables religion", UniqueTarget.Era),
    FreeExtraBeliefs("May choose [amount] additional [beliefType] beliefs when [foundingOrEnhancing] a religion", UniqueTarget.Global),
    FreeExtraAnyBeliefs("May choose [amount] additional belief(s) of any type when [foundingOrEnhancing] a religion", UniqueTarget.Global),
    StatsWhenAdoptingReligion("[stats] when a city adopts this religion for the first time", UniqueTarget.Global, flags = setOf(UniqueFlag.AcceptsSpeedModifier)),
    NaturalReligionSpreadStrength("[relativeAmount]% Natural religion spread [cityFilter]", UniqueTarget.FollowerBelief, UniqueTarget.Global,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),
    ReligionSpreadDistance("Religion naturally spreads to cities [amount] tiles away", UniqueTarget.Global, UniqueTarget.FollowerBelief),
    MayNotGenerateGreatProphet("May not generate great prophet equivalents naturally", UniqueTarget.Global),
    FaithCostOfGreatProphetChange("[relativeAmount]% Faith cost of generating Great Prophet equivalents", UniqueTarget.Global),
    SecondaryReligionPantheon("Cities with a majority religion also get the Pantheon belief bonus of the second most popular religion", UniqueTarget.Global,
        docDescription = "The second most popular religion of a city is the one with the most followers among the major religions other than its majority religion " +
            "(ties go to the one with more pressure). Its Pantheon belief, the first one if it has several, applies to the city as if it were the belief of the majority religion"),
    BonusReformationBelief("If you founded a religion, gain a bonus Reformation belief", UniqueTarget.Global,
        docDescription = "Once, as soon as the civilization has founded a religion that has no Reformation belief yet: " +
            "a free belief of the type `Reformation` can be chosen, like with `Gain a free [beliefType] belief`"),
    ErodesOtherReligionPressure("Spreading religion erodes [positiveAmount]% of the pressure of the other religions in the city", UniqueTarget.FounderBelief,
        docDescription = "Read from the founder beliefs of the religion that is spread. Applies to units that do not remove the other religions altogether (see `Removes other religions when spreading religion`). " +
            "As in Vox Populi (CvCityReligions::ErodeOtherReligiousPressure), the percentage (at most 100, summed over the beliefs) is taken of the pressure that each other religion has in the city before the spread adds its own, " +
            "pantheons included; the citizens of no religion are not eroded"),
    ReligionPressureRetention("[positiveAmount]% of the pressure of this religion in a city remains when other religions are removed from it", UniqueTarget.FounderBelief,
        docDescription = "Read from the founder beliefs of the religion that would be removed, which keeps that share of its pressure instead of losing all of it " +
            "when a unit removes other religions (Inquisitors, Great Prophets)"),
    SpyReligionPressure("Spies exert [positiveAmount] times the natural religious pressure on the cities they occupy", UniqueTarget.FounderBelief,
        docDescription = "Every turn, each living spy of the founder of a religion adds this multiple of the pressure that a nearby city exerts to the religion in the city the spy is in, " +
            "if the religion already has a presence there (with the mod constant religiousSpreadLikeVp: also where it has none, and only for major civilizations' spies that are not travelling)"),
    SpyReligionPressureErosion("Spies erode [positiveAmount] times the natural religious pressure of the other religions in the cities they occupy", UniqueTarget.FounderBelief,
        docDescription = "Read only with the mod constant religiousSpreadLikeVp. Every turn, each spy of a major civilization whose state religion has this belief takes this multiple " +
            "of the pressure that a nearby city exerts away from each other religion in the city the spy is in, down to nothing; pantheons and atheism are left alone"),
    HappinessForEachSpyInACity("[positiveAmount] Happiness for each of our spies in a city", UniqueTarget.FounderBelief,
        docDescription = "Happiness of the civilization with the founder benefits of the religion, for each of its spies that is in a city, its own or another's, " +
            "and neither dead nor moving"),
    TradeRouteReligionPressure("[relativeAmount]% religious pressure along trade routes that start in our cities", UniqueTarget.Global,
        docDescription = "Cities linked by a trade route, of any civilization and in either direction, push the religion they follow on each other every turn as if they were close enough " +
            "(once only if they are). The pressure along a route that starts in a city of the civilization with this unique is changed by this percentage. " +
            MULTIPLICATIVE_BONUS_EXPLANATION),

    /// Espionage
    SpyEffectiveness("[relativeAmount]% spy effectiveness [cityFilter]", UniqueTarget.Global),
    EnemySpyEffectiveness("[relativeAmount]% enemy spy effectiveness [cityFilter]", UniqueTarget.Global),
    EnemySpyStealingRisk("[relativeAmount]% enemy spy stealing risk [cityFilter]", UniqueTarget.Global,
        docDescription = "Scales the dice roll (random roll plus the defending counter-intelligence spy's skill) that decides how an enemy spy fares when stealing technology " +
            "in matching cities of this civilization; a higher roll means more detection, and from 200 the spy is killed. `[+100]` doubles the roll. Does not affect election rigging."),
    RiggingElectionVotes("[relativeAmount]% votes when rigging City-State elections", UniqueTarget.Global,
        docDescription = "Multiplies the votes our spies get in City-State elections. " +
            "Note that the original reads this modifier from the City-State's own policies, which would never help the spy's owner; here it is read from the spy's owner."),
    RigElectionInfluence("[relativeAmount]% influence from rigged City-State elections", UniqueTarget.Global,
        docDescription = "Only with the ModConstants `espionageLikeVp`. Multiplies what we gain when we win a rigged election and what the others lose to us (Policies.RigElectionInfluenceModifier, " +
            "CvMinorCivAI::DoElection, V:CvMinorCivAI.cpp:15213). Not the votes of [RiggingElectionVotes], which is Brave New World's"),
    SpyStartingLevel("New spies start with [amount] level(s)", UniqueTarget.Global),
    CounterIntelligenceSpyRankBonus("Spies in [cityFilter] cities act as though they have [relativeAmount] levels for [spyAction]", UniqueTarget.Global,
        docDescription = "Temporary effective rank change ([relativeAmount] added to rank, e.g. +1) for spies doing the given action in a matching city. " +
            "Does not permanently level the spy. Stacks additively, capped by maxSpyRank."),
    EspionageNetworkPoints("[relativeAmount] Network Points per turn for our spies in foreign cities", UniqueTarget.Global, UniqueTarget.FounderBelief,
        docDescription = "Only with the ModConstants `espionageLikeVp`. Added to the base of every spy's Network Points a turn (Policies.EspionageNetworkPoints and the Enhancer belief's " +
            "`Beliefs.EspionageNetworkPoints`: CvPlayerEspionage::CalcNetworkPointsPerTurn)"),
    PassiveSpyBonusPercent("[relativeAmount]% Science from the passive bonuses of our spies", UniqueTarget.Global,
        docDescription = "Only with the ModConstants `espionageLikeVp`. Changes the science the spies' passive bonuses (`SpyStealsSciencePercent`) bring in " +
            "(CvPlayer::GetSciencePerTurnFromPassiveSpyBonusesTimes100, Policies.PassiveEspionageBonusModifier)"),
    StatPercentPerSpyPoints("[relativeAmount]% [stat] [cityFilter] per [positiveAmount] Spy Points ever accumulated, up to [positiveAmount]%", UniqueTarget.Global,
        docDescription = "Only with the ModConstants `spyPointsLikeVp`. The percent grows by the first amount for every second amount of spy points the civilization has ever gained " +
            "(not those it spent on spies), in whole steps of that size, up to the last amount (Policy_YieldModifierFromActiveSpies, CvCity::getBaseYieldRateModifier)"),
    SpyRevealsCityScreen("Reveals the city screen to the spy's owner", UniqueTarget.SpyBonus,
        docDescription = "The spy's owner can look into the city's screen (SpyPassiveBonuses.RevealCityScreen)"),
    SpyStealsSciencePercent("[positiveAmount]% of the city's Science goes to the spy's owner", UniqueTarget.SpyBonus,
        docDescription = "Every turn the spy's owner gets this percent of the science the city makes, summed over the owner's spies (SpyPassiveBonuses.SciencePercentAdded)"),
    SpyExtraVision("[positiveAmount] more tile(s) of vision around the city", UniqueTarget.SpyBonus,
        docDescription = "The spy's owner sees this many more rings of tiles around the city (SpyPassiveBonuses.TilesRevealed), on top of the one a set up spy sees"),
    DiplomatVoteTradePercent("[positiveAmount]% of Congress votes can be traded with this civilization", UniqueTarget.SpyBonus,
        docDescription = "A diplomat's bonus (SpyPassiveBonusesDiplomat.VoteTradePercent), read by the World Congress"),
    DiplomatTradeRouteGoldPercent("[positiveAmount]% Gold on trade routes between us", UniqueTarget.SpyBonus,
        docDescription = "A diplomat's bonus (SpyPassiveBonusesDiplomat.TradeRouteGoldBonus), read by the trade route model"),
    DiplomatUncoversIntrigue("The spy uncovers intrigue", UniqueTarget.SpyBonus,
        docDescription = "A diplomat's bonus (SpyPassiveBonusesDiplomat.ReceiveIntrigues): the diplomat finds out what the civilization plans"),
    CitySecurity("[relativeAmount] City Security [cityFilter]", UniqueTarget.Global, UniqueTarget.SpyMission,
        docDescription = "Only with the ModConstants `espionageLikeVp`. Added to the security of matching cities, which lowers the Network Points that enemy spies gather in them " +
            "(CvCity::CalculateCitySecurity, V:CvCity.cpp:25992-26085). Buildings, policies and wonders give it, and a counterspy focus while its spy counters spies in the city"),
    StealTechnologies("Steal [positiveAmount] random technology/technologies the target knows and we can research", UniqueTarget.SpyMission,
        docDescription = "A spy mission's effect (CvCity::DoEventChoice, StealNumTechs): the spy's owner learns this many technologies the city's owner has and the owner could research now, " +
            "chosen at random. The mission cannot be done when there are fewer"),
    MissionNeeds("Needs [spyMissionRequirement]", UniqueTarget.SpyMission,
        docDescription = "A condition of a spy mission beside its technology, city filter and the focus that blocks it (CvCity::IsCityEventChoiceValid, NoFreshWater V:CvCity.cpp:4191, HasTradeConnection 4412, " +
            "EnemyUnhappy 4721, RequiresNotPuppet): the city has no fresh water, it is the start or the end of a trade route of any civilization, its owner is unhappy, or it is no puppet, " +
            "or `the city` for a condition that is only its modifiers. The unique's conditionals are tested with the target city, so `Needs [the city] <in cities with a [Temple]>` is how a mission asks for a " +
            "building and `<in cities without a [Medical Lab]>` for the lack of one. The mission cannot be done where any of its `Needs` is not met"),
    StealTreasury("Steal [positiveAmount]% of the treasury of the target", UniqueTarget.SpyMission,
        docDescription = "A spy mission's effect (CvCity::DoEventChoice, StealFromTreasuryPercent, V:CvCity.cpp:6616-6630): the spy's owner takes this percent of the gold of the city's owner, divided by the " +
            "game speed's production cost modifier (more on a faster speed), rounded down"),
    SiphonYield("Siphon [positiveAmount]% of the [stat] of the city for [positiveAmount] turns", UniqueTarget.SpyMission,
        docDescription = "A spy mission's effect (CvCity::DoEventChoice, YieldSiphon, V:CvCity.cpp:6822-6843): for the given turns the spy's owner gains, and the city's owner loses, each turn the amount " +
            "the city yielded at the moment of the mission, whole points, not changed by the owner's modifiers afterwards. Each side keeps it as a temporary `[stats]` unique of the civilization " +
            "(flat, added after the cities, like the passive spy science)"),
    PillageAroundCity("Pillage [positiveAmount]% of the [improvementFilter] improvements in the city's tiles", UniqueTarget.SpyMission,
        docDescription = "A spy mission's effect (CvCity::DoEventChoice, PillageFortificationsChance, V:CvCity.cpp:7097-7122): every unpillaged improvement of the city's tiles, except in the city centre, " +
            "that matches the filter (the ruleset tags the improvements it counts as fortifications) is pillaged with the chance, rolled for each tile unless it is 100"),
    PillageResourcesAroundCity("Pillage [positiveAmount]% of the improved resource tiles in the city's tiles", UniqueTarget.SpyMission,
        docDescription = "A spy mission's effect (CvCity::DoEventChoice, PillageResourceTilesChance, V:CvCity.cpp:7047-7074): every tile of the city with a resource whose improvement is unpillaged and " +
            "connects it is pillaged with the chance, rolled for each tile unless it is 100"),
    PillageRoadsAroundCity("Pillage [positiveAmount]% of the roads in the city's tiles", UniqueTarget.SpyMission,
        docDescription = "A spy mission's effect (CvCity::DoEventChoice, PillageRoadsChance, V:CvCity.cpp:7075-7096): every unpillaged road or railroad of the city's tiles, except in the city centre, is " +
            "pillaged with the chance, rolled for each tile unless it is 100"),
    CitySapped("City is sapped", UniqueTarget.Global,
        docDescription = "Only with the ModConstants `espionageLikeVp`, given by a spy mission with `<for [amount] turns>` (CvCity::GetSappedTurns, V:CvCity.cpp:21936, 33031): the city cannot make a ranged " +
            "strike and counts as blockaded. The strike and the blockade read it in the military code"),
    DiplomatRevealsTrueApproaches("The spy reveals the true approaches of this civilization", UniqueTarget.SpyBonus,
        docDescription = "A diplomat's bonus (SpyPassiveBonusesDiplomat.RevealTrueApproaches)"),

    /// Things you get at the start of the game
    StartingTech("Starting tech", UniqueTarget.Tech),
    StartsWithTech("Starts with [tech]", UniqueTarget.Nation),
    StartsWithPolicy("Starts with [policy] adopted", UniqueTarget.Nation),
    StartsFirstAlongOcean("Chooses its start region before the other civilizations with a Coast start bias", UniqueTarget.Nation, flags = UniqueFlag.setOfHiddenToUsers),
    StartBias("Start bias [terrainFilter]", UniqueTarget.Nation, UniqueTarget.CityState,
        docDescription = "Same effect as a Nation startBias field entry. Merged with the startBias field " +
            "and, for city-states, with matching uniques on their CityStateType. " +
            "Conditionals run against GameInfo only during map generation / start placement " +
            "(no Civilization — it may be only partially initialized). " +
            "Do not use conditionals that require tiles, cities, or units."),

    /// Victory
    TriggersVictory("Triggers victory", UniqueTarget.Global),
    TriggersCulturalVictory("Triggers a Cultural Victory upon completion", UniqueTarget.Global),

    /// Misc.
    MayBuyConstructionsInPuppets("May buy items in puppet cities", UniqueTarget.Global),
    MayNotAnnexCities("May not annex cities", UniqueTarget.Global),
    BorrowsCityNames("\"Borrows\" city names from other civilizations in the game", UniqueTarget.Global),
    CitiesAreRazedXTimesFaster("Cities are razed [amount] times as fast", UniqueTarget.Global),

    TechBoostWhenScientificBuildingsBuiltInCapital("Receive a tech boost when scientific buildings/wonders are built in capital", UniqueTarget.Global),
    ResearchableMultipleTimes("Can be continually researched", UniqueTarget.Tech),

    GoldenAgeLength("[relativeAmount]% Golden Age length", UniqueTarget.Global,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),

    PopulationLossFromNukes("Population loss from nuclear attacks [relativeAmount]% [cityFilter]", UniqueTarget.Global),
    GarrisonDamageFromNukes("Damage to garrison from nuclear attacks [relativeAmount]% [cityFilter]", UniqueTarget.Global),

    SpawnRebels("Rebel units may spawn", UniqueTarget.Global),

    OnlyFirstAvailableChoiceIsChosen("Only the first available choice is offered", UniqueTarget.Event,
        docDescription = "When triggered, only the first choice (in declaration order) whose conditionals apply is offered. This makes the event equivalent to a `when`/`case` statement."),

    // endregion Other global uniques

    // endregion 01 Global uniques


    ///////////////////////////////////////// region 02 CONSTRUCTION UNIQUES /////////////////////////////////////////

    Unbuildable("Unbuildable", UniqueTarget.Building, UniqueTarget.Unit, UniqueTarget.Improvement,
        docDescription = "Blocks from being built, possibly by conditional. However it can still appear in the menu and be bought with other means such as Gold or Faith"),
    CannotBePurchased("Cannot be purchased", UniqueTarget.Building, UniqueTarget.Unit),
    CanBePurchasedWithStat("Can be purchased with [stat] [cityFilter]", UniqueTarget.Building, UniqueTarget.Unit),
    CanBePurchasedForAmountStat("Can be purchased for [amount] [stat] [cityFilter]", UniqueTarget.Building, UniqueTarget.Unit),
    CanOnlyBePurchasedInCitiesWith("Can only be purchased in cities with [buildingName]", UniqueTarget.Unit,
        docDescription = "Buying the unit with gold needs the building (or one that replaces it) in the city; building it is not affected " +
            "(the original's `Unit_BuildingClassPurchaseRequireds`, CvCity::IsCanPurchase)"),
    MaxNumberBuildable("Limited to [amount] per Civilization", UniqueTarget.Building, UniqueTarget.Unit),
    
    /** A special unique, as it only activates [RejectionReasonType] when it has conditionals that *do not* apply.
     * Meant to be used together with conditionals, like `"Only available <after adopting [Piety]> <while the empire is happy>"`.
     * Restricts Upgrade/Transform pathways.
     * @See [CanOnlyBeBuiltWhen]
     */
    IdeologyBranch("Is an ideology", UniqueTarget.Policy,
        docDescription = "Marks a policy branch as an ideology: a civilization has at most one (the others of the rules must make them exclusive, as `Only available <before adopting [policy]>`), " +
            "adopting it costs nothing and is not a purchase, and its tenets are the policies of the branch that have a `Tenet Level [amount]` tag. " +
            "Tenets of a level above 1 are limited by the rules of the ruleset, see the Brave New World ideologies for the usual way. See also `[positiveAmount] Free Tenets`"),
    OnlyAvailable("Only available", UniqueTarget.Unit, UniqueTarget.Building, UniqueTarget.Improvement,
        UniqueTarget.Policy, UniqueTarget.Tech, UniqueTarget.Promotion, UniqueTarget.Ruins,
        UniqueTarget.FollowerBelief, UniqueTarget.FounderBelief, UniqueTarget.Event, UniqueTarget.EventChoice,
        UniqueTarget.Victory, UniqueTarget.Resolution,
        docDescription = "Meant to be used together with conditionals, like \"Only available <after adopting [policy]> <while the empire is happy>\". Only allows Building when ALL conditionals are met. Will also block Upgrade and Transform actions. See also CanOnlyBeBuiltWhen"),
    Unavailable("Unavailable", UniqueTarget.Unit, UniqueTarget.Building, UniqueTarget.Improvement,
        UniqueTarget.Policy, UniqueTarget.Tech, UniqueTarget.Promotion, UniqueTarget.Ruins,
        UniqueTarget.FollowerBelief, UniqueTarget.FounderBelief, UniqueTarget.Event, UniqueTarget.EventChoice,
        UniqueTarget.Victory, UniqueTarget.Resolution,
        docDescription = "Meant to be used together with conditionals, like \"Unavailable <after generating a Great Prophet>\"."),
    CannotBuildBuildings("Cannot build [buildingFilter] buildings", UniqueTarget.Global),
    ConvertFoodToProductionWhenConstructed("Excess Food converted to Production when under construction", UniqueTarget.Building, UniqueTarget.Unit),
    RequiresPopulation("Requires at least [amount] population", UniqueTarget.Building, UniqueTarget.Unit),
    RequiresAdoptedPolicies("Requires [positiveAmount] adopted Policies", UniqueTarget.Building,
        docDescription = "The civilization must have adopted this many policies, not counting the branches and their finishers (the original's `Buildings.NumPoliciesNeeded` of the wonders, " +
            "CvPlayer::canConstruct, V:CvPlayer.cpp:14578-14650); not for City-States and barbarians. Lowered by `Wonders need 1 fewer adopted Policy for every [positiveAmount] allied City-States`"),

    TriggersAlertOnStart("Triggers a global alert upon build start", UniqueTarget.Building, UniqueTarget.Unit),
    TriggersAlertOnCompletion("Triggers a global alert upon completion", UniqueTarget.Building, UniqueTarget.Unit),
    //endregion

    ///////////////////////////////////////// region 03 BUILDING UNIQUES /////////////////////////////////////////


    CostIncreasesPerCity("Cost increases by [amount] per owned city", UniqueTarget.Building, UniqueTarget.Unit),
    CostIncreasesWhenBuilt("Cost increases by [amount] when built", UniqueTarget.Building, UniqueTarget.Unit),
    CostIncreasesPerEraAfterSecond("Cost increases by [amount] for every era after the second", UniqueTarget.Unit,
        docDescription = "Added to the base cost before any percentage, once for each era of the owner after its second (Medieval era: once; the eras counted as the original and the `lastEra` of AI.json count them), as Vox Populi's " +
            "`Units.ProductionCostAddedPerEra` (Emissary, Envoy, Diplomat and Ambassador 150, Caravan and Cargo Ship 75)"),
    CostPercentageChange("[amount]% production cost", UniqueTarget.Building, UniqueTarget.Unit,
        docDescription = "Intended to be used with conditionals to dynamically alter construction costs. $MULTIPLICATIVE_BONUS_EXPLANATION"),

    /** Triggers [RejectionReasonType] when any conditional does NOT apply.
     * Doesn't restrict Upgrade/Transform pathways.
     * @see [OnlyAvailable]
     */
    CanOnlyBeBuiltWhen("Can only be built", UniqueTarget.Building, UniqueTarget.Unit,
        docDescription = "Meant to be used together with conditionals, like \"Can only be built <after adopting [policy]> <while the empire is happy>\". Only allows Building when ALL conditionals are met. Will also NOT block Upgrade and Transform actions. See also OnlyAvailable."),

    MustHaveOwnedWithinTiles("Must have an owned [tileFilter] within [amount] tiles", UniqueTarget.Building),

    StatsOnDomesticRoutesFromCity("[stats] on domestic trade routes that start in this city", UniqueTarget.Building,
        docDescription = "Added to the yield of every food or production route of the civilization that starts in the city, before the route's percentage modifiers " +
            "(Vox Populi's `Building_YieldFromInternalTR`, V:CvTradeClasses.cpp:4157, 4217). Only this city's own buildings count, whatever the unique says about the scope. " +
            "Only read with `tradeRouteModelLikeVp`"),
    StatsWhenTradeRoutePasses("[stats] while any trade route passes through this city", UniqueTarget.Building,
        docDescription = "Added to the city while the path of any trade route of any civilization goes over the city's tile (Vox Populi's `Building_YieldChangesFromPassingTR`, " +
            "V:CvCity.cpp:23328 with CvPlot::IsTradeUnitRoute, V:CvTradeClasses.cpp:1376-1402: the path, not the place the trade unit stands now). Only this city's own buildings count"),


    // Todo nuclear weapon and spaceship enabling requires a rethink.
    // This doesn't actually directly affect anything, the "Only available <if [Manhattan Project] is constructed>" of the nuclear weapons does that.
    EnablesNuclearWeapons("Enables nuclear weapon", UniqueTarget.Building),

    MustBeOn("Must be on [tileFilter]", UniqueTarget.Building),
    MustNotBeOn("Must not be on [tileFilter]", UniqueTarget.Building),
    MustBeNextTo("Must be next to [tileFilter]", UniqueTarget.Building, UniqueTarget.Improvement),
    MustNotBeNextTo("Must not be next to [tileFilter]", UniqueTarget.Building),

    Unsellable("Unsellable", UniqueTarget.Building),
    ObsoleteWith("Obsolete with [tech]", UniqueTarget.Building, UniqueTarget.Resource, UniqueTarget.Improvement),
    IndicatesCapital("Indicates the capital city", UniqueTarget.Building),
    MovesToNewCapital("Moves to new capital when capital changes", UniqueTarget.Building),
    AllowsAirlift("Allows airlifts to and from this city", UniqueTarget.Building,
        docDescription = "A land unit that has not moved this turn and stands in, or next to, a city with this can be airlifted to a free land tile in, or next to, another city of the same civilization with this, " +
            "unless an enemy unit is adjacent to that tile. Airlifting uses up the unit's movement."),
    ProvidesExtraLuxuryFromCityResources("Provides 1 extra copy of each improved luxury resource near this City", UniqueTarget.Building),

    DestroyedWhenCityCaptured("Destroyed when the city is captured", UniqueTarget.Building),
    NotDestroyedWhenCityCaptured("Never destroyed when the city is captured", UniqueTarget.Building),
    // ---- (StageConquest / M5) building capture chance like Vox Populi ----
    /** VP 5.4.8 CvPlayer::IsValidBuildingForPlayer, CvBuildingEntry::GetConquestProbability (Buildings.ConquestProb): the chance a building is kept in a conquered city. */
    SurvivesCityCaptureChance("Has a [nonNegativeAmount]% chance of surviving when the city is captured", UniqueTarget.Building,
        docDescription = "The chance, rolled once per building when a city is conquered, that this building is not destroyed (Buildings.ConquestProb). 0 destroys it, 100 keeps it. " +
            "Buildings with `Destroyed when the city is captured` or `Never destroyed when the city is captured`, wonders and the capital's buildings are not rolled. " +
            "Conditionals are not evaluated. Only read with the ModConstants switch `conquestLikeVp`; without a unique the chance is `conquestConstants.buildingSurvivalPercent`."),
    GoldFromCapturingCity("[relativeAmount]% Gold given to enemy if city is captured", UniqueTarget.Building),

    RemovesAnnexUnhappiness("Removes extra unhappiness from annexed cities", UniqueTarget.Building),
    HappinessNotLimitedByPopulation("Happiness from this building is not limited by the population of the city", UniqueTarget.Building,
        docDescription = "Only matters with the ModConstants `localHappinessCappedByPopulation`, which limits the happiness of the buildings of a city to its population. " +
            "Civ V's `UnmoddedHappiness` buildings (Circus Maximus, Notre Dame, Eiffel Tower, Prora) are exempt from that."),
    ConnectTradeRoutes("Connects trade routes over water", UniqueTarget.Building),
    GreatWorkSlots("Has [positiveAmount] [greatWorkSlotType] Great Work slots", UniqueTarget.Building,
        docDescription = "Great Works of that type can be placed in the building, one in each slot. Several of these uniques add their slots together, in the order they are written"),
    AllowsDomesticTradeRoutes("Allows [stat] trade routes between your cities", UniqueTarget.Building,
        docDescription = "In this city, food or production routes to other cities of the same civilization can start. Only Food and Production are meaningful for [stat]."),
    GainBuildingWhereBuildable("Automatically built in all cities where it is buildable", UniqueTarget.Building),

    CreatesOneImprovement("Creates a [improvementName] improvement on a specific tile", UniqueTarget.Building,
        docDescription = "When choosing to construct this building, the player must select a tile where the improvement can be built." +
                " Upon building completion, the tile will gain this improvement." + 
                " Limited to one per building.",
        flags = UniqueFlag.setOfNoConditionals
        ),
    //endregion

    ///////////////////////////////////////// region 04 UNIT UNIQUES /////////////////////////////////////////

    // Unit action uniques
    // Unit actions should look like: "Can {action description}, to allow them to be combined with modifiers

    FoundCity("Founds a new city", UniqueTarget.UnitAction),
    FoundPuppetCity("Founds a new puppet city", UniqueTarget.UnitAction),
    ConstructImprovementInstantly("Can instantly construct a [improvementFilter] improvement", UniqueTarget.UnitAction),
    // TODO: Should be replaced by "Can instantly construct a [] improvement <by consuming this unit>"
    CreateWaterImprovements("May create improvements on water resources", UniqueTarget.Unit),
    BuildImprovements("Can build [improvementFilter/terrainFilter] improvements on tiles", UniqueTarget.Unit),
    ChooseAncientRuinsReward("May choose the reward when entering Ancient Ruins", UniqueTarget.Unit, UniqueTarget.Promotion),
    CanSpreadReligion("Can Spread Religion", UniqueTarget.UnitAction),
    CanRemoveHeresy("Can remove other religions from cities", UniqueTarget.UnitAction),
    MayFoundReligion("May found a religion", UniqueTarget.UnitAction),
    MayEnhanceReligion("May enhance a religion", UniqueTarget.UnitAction),

    AddInCapital("Can be added to [comment] in the Capital", UniqueTarget.Unit),
    PreventSpreadingReligion("Prevents spreading of religion to the city it is next to", UniqueTarget.Unit),
    RemoveOtherReligions("Removes other religions when spreading religion", UniqueTarget.Unit),

    MayParadrop("May Paradrop to [tileFilter] tiles up to [positiveAmount] tiles away", UniqueTarget.Unit),
    CanAirsweep("Can perform Air Sweep", UniqueTarget.Unit),

    CanSpeedupConstruction("Can speed up construction of a building", UniqueTarget.Unit),
    CanSpeedupSpaceshipPartConstruction("Units that can speed up construction of a building can also speed up construction of spaceship parts", UniqueTarget.Global),
    CanSpeedupWonderConstruction("Can speed up the construction of a wonder", UniqueTarget.Unit),
    CanHurryResearch("Can hurry technology research", UniqueTarget.Unit),
    CanHurryPolicy("Can generate a large amount of culture", UniqueTarget.Unit),
    EstablishTradeRoutes("Can establish trade routes with a base range of [positiveAmount] tiles, travelling [positiveAmount] tiles per turn", UniqueTarget.Unit,
        docDescription = "Such a unit is used up when it establishes a route, and a new one appears in the city of origin when the route ends. " +
            "Trade routes over land or water follow the domain of the unit. The number of routes is limited by [TradeRouteSlots]."),
    CanTradeWithCityStateForGoldAndInfluence("Can undertake a trade mission with City-State, giving a large sum of gold and [amount] Influence", UniqueTarget.Unit),
    SellExoticGoods("Can sell [positiveAmount] exotic goods", UniqueTarget.Unit,
        docDescription = "Each unit can sell this many times beside peaceful foreign territory. Each sale earns 100–400 Gold and 10–30 XP, " +
            "scaling with distance from the owner's capital divided by half the sum of the map width and height (CvUnit::sellExoticGoods)."),
    CanTransform("Can transform to [unit]", UniqueTarget.UnitAction,
        docDescription = "By default consumes all movement"),

    AutomationPrimaryAction("Automation is a primary action", UniqueTarget.Unit, flags = UniqueFlag.setOfHiddenToUsers),

    // Strength bonuses
    Strength("[relativeAmount]% Strength", UniqueTarget.Unit, UniqueTarget.Global,
        docDescription = ADDITIVE_BONUS_EXPLANATION),
    StrengthAmount("[relativeAmount] Strength", UniqueTarget.Unit, UniqueTarget.Global),
    StrengthNearCapital("[relativeAmount]% Strength decreasing with distance from the capital", UniqueTarget.Unit, UniqueTarget.Global),
    ReligiousStrengthOwnLands("[relativeAmount]% Strength for land units in territory friendly to us against units of major civilizations", UniqueTarget.FounderBelief, UniqueTarget.FollowerBelief,
        docDescription = RELIGIOUS_STRENGTH_EXPLANATION + " Vox Populi's `Beliefs.CombatBonusOwnLands`: the battle tile is ours or opens its borders to us"),
    ReligiousStrengthOwnLandsOtherReligion("[relativeAmount]% Strength for land units in territory friendly to us against units of major civilizations with another state religion", UniqueTarget.FounderBelief, UniqueTarget.FollowerBelief,
        docDescription = RELIGIOUS_STRENGTH_EXPLANATION + " Vox Populi's `Beliefs.CombatBonusVersusOtherReligionOwnLands`: as the one without the other religion, but only when the other civilization's state religion is not ours (or it has none)"),
    ReligiousStrengthTheirLands("[relativeAmount]% Strength for land units in territory friendly to the enemy against units of major civilizations", UniqueTarget.FounderBelief, UniqueTarget.FollowerBelief,
        docDescription = RELIGIOUS_STRENGTH_EXPLANATION + " Vox Populi's `Beliefs.CombatBonusTheirLands`: the battle tile is the other civilization's or opens its borders to it"),
    ReligiousStrengthTheirLandsOtherReligion("[relativeAmount]% Strength for land units in territory friendly to the enemy against units of major civilizations with another state religion", UniqueTarget.FounderBelief, UniqueTarget.FollowerBelief,
        docDescription = RELIGIOUS_STRENGTH_EXPLANATION + " Vox Populi's `Beliefs.CombatBonusVersusOtherReligionTheirLands`: as the one without the other religion, but only when the other civilization's state religion is not ours (or it has none)"),
    FlankAttackBonus("[relativeAmount]% to Flank Attack bonuses", UniqueTarget.Unit, UniqueTarget.Global,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),
    StrengthForAdjacentEnemies("[relativeAmount]% Strength for enemy [mapUnitFilter] units in adjacent [tileFilter] tiles", UniqueTarget.Unit),
    StrengthBonusInRadius("[relativeAmount]% Strength bonus for [mapUnitFilter] units within [amount] tiles", UniqueTarget.Unit),
    SappingBonusInRadius("[relativeAmount]% Strength bonus for [mapUnitFilter] units within [amount] tiles attacking a city this unit is adjacent to", UniqueTarget.Unit,
        docDescription = "Applies to attacks of your units that are of the same domain as this unit and not on this unit's tile, "
            + "against a city next to this unit. The best bonus counts, bonuses of several units do not add up."),
    HeavyCharge("Heavy Charge", UniqueTarget.Unit,
        docDescription = "When attacking a unit in melee: +50% Strength if it cannot fall back (all three tiles behind it, away from the attacker, are blocked), " +
            "and if the attack does more damage than it takes the defender, if it survives, falls back and the attacker advances."),

    // Stat bonuses
    AdditionalAttacks("[amount] additional attacks per turn", UniqueTarget.Unit, UniqueTarget.Global),
    Movement("[amount] Movement", UniqueTarget.Unit, UniqueTarget.Global),
    Sight("[amount] Sight", UniqueTarget.Unit, UniqueTarget.Global, UniqueTarget.Terrain, UniqueTarget.Improvement),
    Range("[amount] Range", UniqueTarget.Unit, UniqueTarget.Global),
    AirInterceptionRange("[relativeAmount] Air Interception Range", UniqueTarget.Unit, UniqueTarget.Global),
    Heal("[amount] HP when healing", UniqueTarget.Unit, UniqueTarget.Global),
    /** VP 5.4.8 CvUnit::GetMaxHitPoints (UnitPromotions.MaxHitPointsChange, CvUnit::changeMaxHitPointsChange): added to the base 100 hit points. */
    MaxHitPointsChange("[amount] maximum hit points", UniqueTarget.Unit,
        docDescription = "Added to the unit's 100 maximum hit points; conditionals are not evaluated (the sum is kept with the unit's uniques). Only read with the ModConstants switch `unitMaxHitPointsLikeVp`; " +
            "the lost health stays the same when the maximum changes (CvUnit::changeMaxHitPointsChange leaves the damage as it is)."),
    ExtraRangedAttack("Before engaging in combat performs an extra ranged attack with [amount]% of melee combat strength", UniqueTarget.Unit),

    SpreadReligionStrength("[relativeAmount]% Spread Religion Strength", UniqueTarget.Unit, UniqueTarget.Global,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),
    StatsWhenSpreading("When spreading religion to a city, gain [amount] times the amount of followers of other religions as [stat]", UniqueTarget.Unit, UniqueTarget.Global),

    // Attack restrictions
    CanOnlyAttackUnits("Can only attack [combatantFilter] units", UniqueTarget.Unit),
    CanOnlyAttackTiles("Can only attack [tileFilter] tiles", UniqueTarget.Unit),
    CannotAttack("Cannot attack", UniqueTarget.Unit),
    MustSetUp("Must set up to ranged attack", UniqueTarget.Unit),
    SelfDestructs("Self-destructs when attacking", UniqueTarget.Unit),
    // VP 5.4.8 CvUnit::GetRangeCombatDamage excludes UNITAI_MISSILE_AIR from garrison absorption.
    // Missile target selection against cities also selects a unit, and is owned by air combat; do not map this alone.
    IgnoresGarrisonAbsorption("Attacks bypass garrison damage absorption", UniqueTarget.Unit),
    CityRangeStrikeModifier("[relativeAmount]% City ranged strike strength", UniqueTarget.Global),
    GarrisonedCityRangeStrikeModifier("[relativeAmount]% City ranged strike strength with a garrison", UniqueTarget.Global),
    AdjacentCityDefenseModifier("[relativeAmount]% defense for this and adjacent cities", UniqueTarget.Unit),
    CityDefensePerWonder("[amount] city strength per [amount] world wonders", UniqueTarget.Building),
    CityDefensePerAirUnit("[amount] city strength per stationed air unit", UniqueTarget.Global),
    AlliedCityStateDefenseModifier("[relativeAmount]% allied city-state defense", UniqueTarget.Global),
    MultipleAttackCityStrikeModifier("[relativeAmount]% city strike strength per previous attack on target", UniqueTarget.Global),
    CityFlatDamageReduction("Cities take [amount] less damage from attacks", UniqueTarget.Global),
    DamageTakenModifier("[relativeAmount]% damage taken", UniqueTarget.Unit, UniqueTarget.Global),
    CityAssaultDamageReduction("[amount]% less damage from cities", UniqueTarget.Unit, UniqueTarget.Global),

    // Attack unrestrictions
    AttackAcrossCoast("Eliminates combat penalty for attacking across a coast", UniqueTarget.Unit),
    AttackOnSea("May attack when embarked", UniqueTarget.Unit),
    AttackAcrossRiver("Eliminates combat penalty for attacking over a river", UniqueTarget.Unit),

    // Missiles
    BlastRadius("Blast radius [amount]", UniqueTarget.Unit),
    IndirectFire("Ranged attacks may be performed over obstacles", UniqueTarget.Unit, UniqueTarget.Global),
    NuclearWeapon("Nuclear weapon of Strength [amount]", UniqueTarget.Unit),

    NoDefensiveTerrainBonus("No defensive terrain bonus", UniqueTarget.Unit, UniqueTarget.Global),
    NoDefensiveTerrainPenalty("No defensive terrain penalty", UniqueTarget.Unit, UniqueTarget.Global),
    // VP 5.4.8 CvUnit::canAcquirePromotion: an AND prerequisite and range bounds supplement the OR list.
    PromotionRequiresPromotion("Requires [promotion] promotion", UniqueTarget.Promotion),
    PromotionMinimumRange("Requires at least [amount] attack range", UniqueTarget.Promotion),
    PromotionMaximumRange("Requires at most [amount] attack range", UniqueTarget.Promotion),
    // --- Mounted flag (StageMounted), read only with ModConstants.mountedUnitFlagLikeVp ---
    /** VP 5.4.8 Units.IsMounted (CvUnitEntry::IsMounted): the unit also counts as a Mounted target for `<vs [Mounted] units>` modifiers (CvUnit::unitCombatModifier). */
    IsMountedUnit("Is a mounted unit", UniqueTarget.Unit),
    /** VP 5.4.8 UnitPromotions.MountedOnly (CvUnit::canAcquirePromotion): only units with `Is a mounted unit` can take this promotion. */
    PromotionMountedOnly("Only for mounted units", UniqueTarget.Promotion),
    /** VP 5.4.8 CvUnit::GetReverseGreatGeneralModifier uses the strongest same-domain enemy aura. */
    EnemyStrengthAura("[relativeAmount]% Strength for enemy [mapUnitFilter] units within [amount] tiles", UniqueTarget.Unit, UniqueTarget.Global),
    StrongerWhenDamaged("Stronger when damaged", UniqueTarget.Unit, UniqueTarget.Global),
    NoDamagePenaltyWoundedUnits("No damage penalty for wounded units", UniqueTarget.Unit, UniqueTarget.Global),
    WoundedUnitDamagePenalty("[amount]% wounded unit damage penalty", UniqueTarget.Global,
        docDescription = "Percentage points added to the share of its lost health that a wounded unit loses in strength and damage dealt (33 by default), " +
            "so `[-25]` leaves 8. The sum is not reduced below 0. Does not apply to cities, and `No damage penalty for wounded units` still removes the penalty entirely."),
    Uncapturable("Uncapturable", UniqueTarget.Unit),
    /** VP 5.4.8 UnitPromotions.CaptureDefeatedEnemy (CvUnit::GetCaptureChance, V:CvUnit.cpp:6790-6840, with CvUnit::IsCaptureDefeatedEnemy V:CvUnit.cpp:6773-6777; CvUnitCombat::GenerateMeleeCombatInfo V:CvUnitCombat.cpp:251-258). */
    CaptureSurroundedEnemy("May capture a surrounded defeated enemy of its domain", UniqueTarget.Unit,
        docDescription = "A melee attack that kills a unit of the attacker's domain takes the unit for the attacker's civilization when the killed unit stood outside a city and the combat units at war with it, of its domain, " +
            "next to it are at least half as many as the tiles next to it that it could enter (terrain only); VP's `GetCaptureChance` is 100 then, 0 otherwise. " +
            "The captured unit is a new one of the same type. Only read with the ModConstants switch `captureDefeatedEnemyLikeVp`."),
    /** VP 5.4.8 UnitPromotions.CapturedUnitsConscripted (CvUnitCombat.cpp:458, CvUnit::createCaptureUnit: PROMOTION_CONSCRIPT, V:CvUnit.cpp:2759-2761). */
    CapturedUnitsGainPromotion("Units it captures gain the [promotion] promotion", UniqueTarget.Unit,
        docDescription = "A military unit this unit captures in combat (with `May capture killed [mapUnitFilter] units` or `May capture a surrounded defeated enemy of its domain`) starts with the promotion. " +
            "Only read with the ModConstants switch `captureDefeatedEnemyLikeVp`."),
    // Capture class block (VP 5.4.8 CvUnit::getCaptureUnitType, UnitInfo Capture)
    /** VP 5.4.8 CvUnit::getCaptureUnitType: the capturer gets `GetSpecificUnitType(Units.Capture)`, its own unit of the captured unit's capture class. */
    BecomesWhenCaptured("Becomes [baseUnitFilter] when captured", UniqueTarget.Unit,
        docDescription = "The unit name the unit becomes for the capturer (the default unit of the capture class; the capturer's own unique replacement is looked up through `getEquivalentUnit`). " +
            "Only read with the ModConstants switch `captureClassLikeVp`; with barbarians involved the unit stays as it is (CvUnit::getCaptureDefinition)."),
    WithdrawsBeforeMeleeCombat("Withdraws before melee combat", UniqueTarget.Unit),
    CannotCaptureCities("Unable to capture cities", UniqueTarget.Unit, UniqueTarget.Global),
    CannotPillage("Unable to pillage tiles", UniqueTarget.Unit, UniqueTarget.Global),

    // ---- StageForms2: promotion columns of Vox Populi without a form, each read only with its ModConstants switch ----
    /** VP 5.4.8 UnitPromotions.ExtraFlankPower (CvUnit::GetFlankPower, ChangeFlankPower; CvPlot::GetNumEnemyUnitsAdjacent with bConsiderFlanking): a unit counts as 1 plus this
     *  when it supports a flank. */
    ExtraFlankPower("[amount] extra flanking power", UniqueTarget.Unit,
        docDescription = "Each flank-supporting unit counts as 1 plus the sum of its `extra flanking power` (VP CvUnit::GetFlankPower), so the flanking bonus of the unit it surrounds is " +
            "10% x that sum. Only read with the ModConstants switch `flankPowerLikeVp`."),
    /** VP 5.4.8 UnitPromotions.CombatChange (CvUnit::setPromotionActive, V:CvUnit.cpp:28025: ChangeBaseCombatStrength). */
    BaseCombatChange("[amount] base combat strength", UniqueTarget.Unit,
        docDescription = "Added to the strength a unit attacks with when it is not a ranged unit and defends with, like VP's base combat strength (CvUnit::GetBaseCombatStrength, V:CvUnit.cpp:16800, 16816); " +
            "not to the ranged strength of a unit that attacks at range and not to the defense of an embarked unit. Amounts stack additively. Only read with the ModConstants switch `promotionStrengthColumnsLikeVp`."),
    /** VP 5.4.8 UnitPromotions.AttackFortifiedMod (CvUnit::GetMaxAttackStrength, V:CvUnit.cpp:16765; GetMaxRangedCombatStrength, V:CvUnit.cpp:17455). */
    AttackFortifiedStrength("[relativeAmount]% Strength when attacking fortified units", UniqueTarget.Unit,
        docDescription = "A bonus (or penalty) to the strength of an attack on a unit that is fortified: it has fortified or guards, and has built up fortification, the condition under which the defender " +
            "gets its Fortification bonus. Added to the other strength modifiers. Only read with the ModConstants switch `promotionStrengthColumnsLikeVp`."),
    /** VP 5.4.8 UnitPromotions.FortifiedModifier (CvUnit::fortifyModifier, V:CvUnit.cpp:18009: FORTIFY_MODIFIER_PER_TURN + GetFortifiedModifier). */
    FortificationBonus("[relativeAmount]% extra fortification bonus", UniqueTarget.Unit,
        docDescription = "Added once to the Fortification bonus of a defending unit that has built up fortification (VP adds it to the flat bonus of a fortified unit, CvUnit::fortifyModifier); " +
            "the bonus is not reduced below 0. Only read with the ModConstants switch `promotionStrengthColumnsLikeVp`."),
    /** VP 5.4.8 UnitPromotions.NoAdjacentUnitMod (CvUnit::GetNoAdjacentUnitModifier; V:CvUnit.cpp:16358-16362, 17106-17110). */
    NoAdjacentUnitStrength("[relativeAmount]% Strength when no friendly military unit is adjacent", UniqueTarget.Unit,
        docDescription = "A strength bonus (or penalty), when attacking or defending, while none of the tiles next to the unit (next to the tile it attacks from, when it attacks) holds a military unit of " +
            "its civilization. Not applied when the unit ignores adjacent units (the tactical simulation). Only read with the ModConstants switch `promotionStrengthColumnsLikeVp`."),
    /** VP 5.4.8 UnitPromotions.CapitalDefenseFalloff and CapitalDefenseLimit (CvUnit::GetCombatModifierFromCapitalDistance, V:CvUnit.cpp:16247-16263). */
    StrengthPerCapitalDistance("[relativeAmount]% Strength per tile of distance from the capital, limited to [relativeAmount]%", UniqueTarget.Unit,
        docDescription = "A strength bonus that grows with the distance, in tiles, of the battle from the unit's civilization's capital, up to the limit (a negative amount per tile shrinks it down to a negative limit instead). " +
            "The battle is on the attacked tile for a melee attack, on the unit's own tile otherwise. The amounts and limits of several such uniques are added up, as VP's promotions do. " +
            "Only read with the ModConstants switch `promotionStrengthColumnsLikeVp`."),
    /** VP 5.4.8 UnitPromotions.CombatModPerCSAlliance (V:CvUnit.cpp:16321-16323, 17172-17174). */
    StrengthPerCityStateAlly("[relativeAmount]% Strength per allied City-State", UniqueTarget.Unit,
        docDescription = "A strength bonus for each City-State allied with the unit's civilization, at most the ModConstants `cityStateAllyStrengthCap` (5 in VP) of them. Only a positive amount counts, " +
            "and not for a City-State's own units. Only read with the ModConstants switch `promotionStrengthColumnsLikeVp`."),
    /** VP 5.4.8 UnitPromotions.RangedFlankAttack (CvUnit::IsRangedFlankAttack; CvUnit::GetMaxRangedCombatStrength, V:CvUnit.cpp:17208). */
    RangedFlankAttack("Ranged attacks get the flanking bonus", UniqueTarget.Unit,
        docDescription = "A ranged unit's attack on a unit gets the flanking bonus, as a melee attack does: for each enemy combat unit next to the target (other than the attacker) of the same domain, " +
            "10% (changed by `% to Flank Attack bonuses`, and counted by `extra flanking power` with the switch `flankPowerLikeVp`). Not in the tactical simulation. Only read with the ModConstants switch `promotionStrengthColumnsLikeVp`."),
    /** VP 5.4.8 UnitPromotions.ChangeDamageValue (CvUnit::setPromotionActive, V:CvUnit.cpp:28115), read by CvUnit::getMeleeCombatDamageCity (V:CvUnit.cpp:5297), CvUnit::getMeleeCombatDamage (V:CvUnit.cpp:5372, 5399),
     *  CvUnit::GetRangeCombatDamage (V:CvUnit.cpp:17792), CvUnit::GetAirStrikeDefenseDamage (V:CvUnit.cpp:17868-17906) and CvCity::rangeCombatDamage (V:CvCity.cpp:33329). */
    ChangeDamageValue("[amount] damage taken in each combat", UniqueTarget.Unit,
        docDescription = "Added to the damage this unit takes in every fight it is dealt damage in (a negative amount protects it), after the percentage modifiers, and the damage is never below 0: melee attacks and retaliation, " +
            "ranged attacks (also by cities), air strikes and air sweeps, and what an air unit takes from the unit it bombs. Not the damage a city takes, not the damage an air unit takes from a city or from interception, " +
            "not splash or tile damage, not terrain or enemy-territory damage. Amounts stack additively. Only read with the ModConstants switch `promotionCombatResultColumnsLikeVp`."),
    /** VP 5.4.8 UnitPromotions.TileDamageIfNotMoved (CvUnit::setPromotionActive, V:CvUnit.cpp:28026; CvUnitCombat::ResolveRangedUnitVsCombat, V:CvUnitCombat.cpp:865-867, 1000-1002; CvUnit::DoExtraPlotDamage, V:CvUnit.cpp:22241-22271). */
    TileDamageIfNotMoved("Ranged attacks deal [amount] extra damage to every enemy unit on the target tile when the unit has not moved", UniqueTarget.Unit,
        docDescription = "When this ranged (not air) unit attacks without having moved or attacked this turn, every enemy unit on the target tile (also those in a city, not trade units, no fortification exception) takes " +
            "the lesser of this amount and the damage the attack deals, before the attack's own damage. A unit that would be killed by the attack anyway is left to it. " +
            "Amounts stack additively. Only read with the ModConstants switch `promotionCombatResultColumnsLikeVp`."),
    /** VP 5.4.8 UnitPromotions.InfluenceFromCombatXpTimes100 (CvUnit::setPromotionActive, V:CvUnit.cpp:28117; CvUnit::changeExperienceTimes100, V:CvUnit.cpp:21996-22030). */
    InfluenceFromCombatXp("[relativeAmount]% of the experience from combat is gained as influence with the nearest City-State", UniqueTarget.Unit,
        docDescription = "A major civilization's unit that gains experience in combat also gives its civilization influence with the nearest City-State it has met (not at war, not permanently allied, not unable to have an ally) equal to this " +
            "percentage of the experience, before the experience cap. Amounts stack additively; only a positive total counts. Only read with the ModConstants switch `promotionCombatResultColumnsLikeVp`."),
    /** VP 5.4.8 UnitPromotions_Terrains / _Features.IgnoreTerrainCostIn (CvUnit::isIgnoreTerrainCostIn, isIgnoreFeatureCostIn; CvUnitMovement::GetCostsForMove). */
    IgnoresTerrainCostIn("Ignores terrain cost in [tileFilter] tiles", UniqueTarget.Unit,
        docDescription = "Entering a matching tile costs 1 movement instead of the terrain's cost (the river crossing still takes the whole turn), before the unit's half-movement and extra movement cost " +
            "uniques apply. Only read with the ModConstants switch `terrainMovementPromotionsLikeVp`."),
    /** VP 5.4.8 UnitPromotions_Terrains / _Features.HalfMove (CvUnitMovement::GetMovementCostMultiplierFromPromotions: the cost is multiplied by 2). */
    HalfMovementIn("Half movement in [tileFilter] tiles", UniqueTarget.Unit,
        docDescription = "The mirror of `Double movement in`: the cost of entering a matching tile is doubled unless the unit also has double movement there. Only read with the " +
            "ModConstants switch `terrainMovementPromotionsLikeVp`."),
    /** VP 5.4.8 UnitPromotions_Terrains / _Features.ExtraMove (CvUnitMovement::GetMovementCostAdderFromPromotions: MOVE_DENOMINATOR x getTerrainExtraMoveCount). */
    ExtraMovementCostIn("[amount] extra movement cost in [tileFilter] tiles", UniqueTarget.Unit,
        docDescription = "Entering a matching tile costs this much more, after the unit's other movement cost modifiers. Only the most specific matching kind counts, in VP's order: " +
            "a Mountain, a Hill, the base terrain, a terrain feature. Only read with the ModConstants switch `terrainMovementPromotionsLikeVp`."),
    /** VP 5.4.8 UnitPromotions.RiverDoubleMove (CvUnitMovement::GetCostsForMove, V:CvUnitMovement.cpp:338-346, reads CvUnit::isRiverDoubleMove). */
    RiverDoubleMove("Moves along the same river for half the movement cost", UniqueTarget.Unit,
        docDescription = "Entering a tile costs half as much (0.5 where the terrain costs 1) when the unit moves between two tiles that touch the same river: each has a river side on the corner they share with " +
            "a common neighbour. Not in a city, not for a unit with half or double movement in the tile, and not where a road is used. Only read with the ModConstants switch `terrainMovementPromotionsLikeVp`."),
    /** VP 5.4.8 UnitPromotions.GainsXPFromScouting (CvUnit::IsGainsXPFromScouting; CvPlot::setRevealed counts, CvUnit::setXY awards). */
    GainsXpFromScouting("Gains XP from scouting", UniqueTarget.Unit,
        docDescription = "Each tile the unit newly reveals to its civilization is worth 1 point, a visible resource scoutXpRandomValue / 4, ancient ruins scoutXpRandomValue / 3 and a natural wonder " +
            "scoutXpRandomValue (ModConstants, 12 as in VP), and every `scoutXpDenominator` points are 1 experience point, scaled by the game speed. City-states and barbarians do not earn it. " +
            "Only read with the ModConstants switch `scoutingXpLikeVp`."),
    /** VP 5.4.8 UnitPromotions.XPFromPillaging (CvUnit::GetXPFromPillaging, CvUnit::pillage, CvUnit::shouldPillage). */
    XpFromPillaging("[amount] XP when pillaging", UniqueTarget.Unit,
        docDescription = "Experience for pillaging an improvement (not a road), scaled by the game speed; barbarians get none. Also makes the AI pillage (CvUnit::shouldPillage). " +
            "Only read with the ModConstants switch `pillageXpLikeVp`."),
    /** VP 5.4.8 UnitPromotions.HealOnPillage (CvUnit::getPillageHealAmount, V:CvUnit.cpp:10388, hasHealOnPillage). */
    HealFullyOnPillaging("Fully heals when pillaging tiles", UniqueTarget.Unit,
        docDescription = "Pillaging an improvement (not a road) heals the unit to its maximum health instead of the usual amount; the heal of the tactical AI's pillage decisions follows. " +
            "Only read with the ModConstants switch `pillageFullHealLikeVp`."),
    /** VP 5.4.8 UnitPromotions.PartialHealOnPillage (CvUnit::getPillageHealAmount, V:CvUnit.cpp:10388). */
    HealMoreOnPillaging("Heals [amount] more HP when pillaging tiles", UniqueTarget.Unit,
        docDescription = "Pillaging an improvement (not a road) heals this much more than the usual 25, added after the percentages of the other pillage heal effects; the heal of the tactical AI's " +
            "pillage decisions follows. Only read with the ModConstants switch `pillagePartialHealLikeVp`."),
    /** VP 5.4.8 UnitPromotions.AOEDamageOnPillage (CvUnit::DoAdjacentPlotDamage, V:CvUnit.cpp:22273-22322, called by CvUnit::pillage at V:CvUnit.cpp:10740-10744). */
    AoeDamageOnPillaging("Deals [amount] damage to adjacent enemy units when pillaging tiles", UniqueTarget.Unit,
        docDescription = "After pillaging an improvement (not a road), every unit of a civilization at war with this one on the six adjacent tiles takes this much damage, except in a city or a " +
            "fortification of its own side, and except trade units; a kill earns the kill rewards but no combat experience. Also makes the AI pillage a tile that would heal the unit " +
            "(CvUnit::shouldPillage). Only read with the ModConstants switch `pillageAoeDamageLikeVp`."),
    /** VP 5.4.8 UnitPromotions.LostWithUpgrade (CvUnit::convert, V:CvUnit.cpp:1937). */
    LostWhenUpgraded("Lost when the unit is upgraded", UniqueTarget.Promotion,
        docDescription = "With promotionLostOnUpgradeLikeVp, this promotion is removed on upgrade unless the new unit type gives it for free."),
    /** VP 5.4.8 UnitPromotions.LostOnGifting (CvUnit::convert bIsGift, CvMinorCivIncomingUnitGift::applyToUnit). */
    LostWhenGifted("Lost when the unit is gifted", UniqueTarget.Promotion,
        docDescription = "A unit that is gifted to another civilization loses this promotion, and gets it back only if its unit type gives it for free. Only read with the ModConstants " +
            "switch `giftPromotionLossLikeVp`."),
    /** VP 5.4.8 Units.MinorCivGift (CvUnitEntry::IsMinorCivGift): CvGame::GetRandomUniqueUnitType, CvPlayer::canTrainUnit. */
    CanBeGiftedByCityStates("Can be gifted by city-states", UniqueTarget.Unit,
        docDescription = "A militaristic city-state may be given this unit as its unique unit whoever it belongs to, even when no civilization of the game could build it, and is somewhat more likely to be; " +
            "no civilization but the barbarians can build it. Only read with the ModConstants switch `cityStateGiftUnitFlagsLikeVp`."),
    /** VP 5.4.8 Units.NoMinorCivGift (CvUnitEntry::IsInvalidMinorCivGift): CvGame::GetRandomUniqueUnitType, CvPlayer::GetCompetitiveSpawnUnitType with bMinorCivGift. */
    CannotBeGiftedByCityStates("Cannot be gifted by city-states", UniqueTarget.Unit,
        docDescription = "A city-state never gives this unit, neither as its unique unit nor as the military unit it gives its patron. Only read with the ModConstants switch `cityStateGiftUnitFlagsLikeVp`."),
    
    // allow any unit to destory cities instead of capturing them, also allows non melee units to destroy cities
    CanDestroyCities("Destroys [cityFilter] cities instead of capturing", UniqueTarget.Unit,
        docDescription = "The unit will destroy [cityFilter] cities instead of capturing them, also allows non-melee units to destroy cities." + "Capital cities (including city states) are immune to this effect."),

    // Movement
    NoMovementToPillage("No movement cost to pillage", UniqueTarget.Unit, UniqueTarget.Global),
    CanMoveAfterAttacking("Can move after attacking", UniqueTarget.Unit),
    TransferMovement("Transfer Movement to [mapUnitFilter]", UniqueTarget.Unit),
    CanMoveImmediatelyOnceBought("Can move immediately once bought", UniqueTarget.Unit),

    SplashDamageVpPromotion("[amount] splash damage from VP promotion", UniqueTarget.Unit,
        docDescription = "VP ranged unit attacks deal up to the primary damage before it is applied to enemies in adjacent range-strikeable plots, excluding cities and qualifying fortifications. Amounts stack additively. Only with the ModConstants switch `splashDamageLikeVp`."),
    AoeDamageOnKillVpPromotion("[amount] AOE damage on kill from VP promotion", UniqueTarget.Unit,
        docDescription = "VP melee kills deal damage to enemies in adjacent plots after a non-suicide attacker advances, excluding cities and qualifying fortifications. Amounts stack additively. Only with the ModConstants switch `aoeDamageOnKillLikeVp`."),
    PlagueMetadataVp("VP plague ID [nonNegativeAmount] priority [nonNegativeAmount] duration [positiveAmount]", UniqueTarget.Unit,
        docDescription = "Marks a promotion as a VP plague (UnitPromotions.PlagueID, PlaguePriority, PromotionDuration): of plagues with the same ID the higher priority one stays and blocks and replaces the lower, " +
            "and it lapses once more turns than the duration have passed since the unit got it. Only data until the ModConstants switch `plagueLikeVp` applies it."),
    PlagueTransferVp("Inflicts VP plague [promotion] on [unitType] units with a [nonNegativeAmount]% chance", UniqueTarget.Unit,
        docDescription = "One row of VP UnitPromotions_Plagues on the promotion of the inflicting unit: the plague passes to an opposing unit of that domain (`Land` or `Water`) with that chance. " +
            "Without a conditional it applies when attacking and when defending, \"<when attacking>\" or \"<when defending>\" (ApplyOnAttack, ApplyOnDefense) restricts it. Only data until the ModConstants switch `plagueLikeVp` applies it."),
    BlocksVpPromotion("Blocks VP promotion [promotion]", UniqueTarget.Unit,
        docDescription = "A unit with this promotion cannot gain the named promotion and loses it if it has it (VP UnitPromotions_BlockedPromotions, CvUnit::IsPromotionBlocked). " +
            "Only data until the ModConstants switch `plagueLikeVp` applies it."),

    // Healing
    HealsOutsideFriendlyTerritory("May heal outside of friendly territory", UniqueTarget.Unit, UniqueTarget.Global),
    HealingEffectsDoubled("All healing effects doubled", UniqueTarget.Unit, UniqueTarget.Global,
        docDescription = "Does not stack"),
    HealsAfterKilling("Heals [amount] damage if it kills a unit", UniqueTarget.Unit, UniqueTarget.Global),
    HealsAfterKillingNonBarbarian("Heals [amount] damage if it kills a non-Barbarian unit", UniqueTarget.Unit),
    EnemyTerritoryDamage("Takes [amount] damage at turn end in enemy territory", UniqueTarget.Unit),
    HealOnlyByPillaging("Can only heal by pillaging", UniqueTarget.Unit, UniqueTarget.Global),
    HealsEvenAfterAction("Unit will heal every turn, even if it performs an action", UniqueTarget.Unit),
    FlatHealingVpPromotion("[amount] HP healed per turn from VP promotion", UniqueTarget.Unit,
        docDescription = "VP CvUnit::ActualHealRate and healRate: flat promotion healing also works after movement if otherwise eligible. " +
            "Only with the ModConstants switch `flatHealingLikeVp`."),
    DoubleHealingVpTerrain("Double healing in [terrainFilter] from VP promotion", UniqueTarget.Unit,
        docDescription = "VP CvUnit::healRate doubles normal healing on the matching terrain or feature. Only with `flatHealingLikeVp`."),
    HealAdjacentUnits("All adjacent units heal [amount] HP when healing", UniqueTarget.Unit),
    /** VP 5.4.8 CvUnit::healRate takes the best same-tile or same-domain adjacent unit heal. */
    HealSameTileUnits("Units on this tile heal [amount] HP when healing", UniqueTarget.Unit),
    /** VP 5.4.8 CvUnit::GetHealFriendlyTerritoryFromNearbyUnit: with `unitHealingLikeVp`, only counts where CvUnit::healRate takes the friendly extra heal. */
    HealTerritoryAura("[amount] HP healing for [mapUnitFilter] units on [tileFilter] tiles within [amount] tiles", UniqueTarget.Unit),
    /** VP 5.4.8 CvUnit::GetHealNeutralTerritoryFromNearbyUnit: counts where CvUnit::healRate takes the neutral extra heal (unowned or non-hostile foreign tiles, and cities of another team). */
    HealNeutralTerritoryAura("[amount] HP healing in neutral territory for [mapUnitFilter] units on [tileFilter] tiles within [amount] tiles", UniqueTarget.Unit),
    /** VP 5.4.8 CvUnit::GetHealEnemyTerritoryFromNearbyUnit: counts on tiles owned by a civilization at war with the unit's owner. */
    HealEnemyTerritoryAura("[amount] HP healing in enemy territory for [mapUnitFilter] units on [tileFilter] tiles within [amount] tiles", UniqueTarget.Unit),

    // Vision
    NoSight("No Sight", UniqueTarget.Unit),
    CanSeeOverObstacles("Can see over obstacles", UniqueTarget.Unit),

    // Carrying
    CarryAirUnits("Can carry [amount] [mapUnitFilter] units", UniqueTarget.Unit,
        docDescription = "Using several of these uniques with complex overlapping filters is supported."),
    CarryExtraAirUnits("Can carry [amount] extra [mapUnitFilter] units", UniqueTarget.Unit, UniqueTarget.Building,
        docDescription = "For buildings, supports using `Air` for `mapUnitFilter` to increase city air unit capacity."),
    CannotBeCarriedBy("Cannot be carried by [mapUnitFilter] units", UniqueTarget.Unit),

    // --- Air basing, land air defense and interception (StageAir) ---
    /** VP 5.4.8 Units.AirUnitCap (CvUnitEntry::GetAirUnitCap, CvPlot::countNumAirUnits): the slots of a city's air unit capacity this unit uses up. */
    CountsAgainstAirUnitCapacity("Counts [amount] against the air unit capacity", UniqueTarget.Unit,
        docDescription = "Only read with the ModConstants switch `airBasingLikeVp`, for air units standing in a city untransported; an air unit without it counts 1. " +
            "A carrier's cargo slots are counted by units and ignore it."),
    /** VP 5.4.8 Units.BaseLandAirDefense and UnitPromotions.LandAirDefenseBonus (CvUnit::GetAirStrikeDefenseDamage), Buildings.CityAirStrikeDefense (CvCity::GetAirStrikeDefenseDamage). */
    AirDefense("[amount] air defense", UniqueTarget.Unit, UniqueTarget.Building,
        docDescription = "The damage this unit (the sum over its own uniques and promotions) or this city (the sum over its buildings) does to an air unit that attacks it, before the " +
            "attacker's interception damage reduction and a random addition. Only read with the ModConstants switch `airDefenseLikeVp`."),
    /** VP 5.4.8 UnitPromotions.EvasionChange (CvUnit::evasionProbability, CvUnitCombat::GenerateAirCombatInfo). */
    EvadeInterception("[amount]% chance to evade interception", UniqueTarget.Unit,
        docDescription = "An air attacker with it rolls this chance (summed, at most 100) before the interceptor rolls its own, and is not intercepted if it succeeds. " +
            "Only read with the ModConstants switch `airInterceptionLikeVp`."),

    // Interception
    ChanceInterceptAirAttacks("[relativeAmount]% chance to intercept air attacks", UniqueTarget.Unit),
    DamageFromInterceptionReduced("Damage taken from interception reduced by [relativeAmount]%", UniqueTarget.Unit),
    DamageWhenIntercepting("[relativeAmount]% Damage when intercepting", UniqueTarget.Unit),
    ExtraInterceptionsPerTurn("[amount] extra interceptions may be made per turn", UniqueTarget.Unit),
    CannotBeIntercepted("Cannot be intercepted", UniqueTarget.Unit),
    CannotInterceptUnits("Cannot intercept [mapUnitFilter] units", UniqueTarget.Unit),
    StrengthWhenAirsweep("[relativeAmount]% Strength when performing Air Sweep", UniqueTarget.Unit),

    UnitMaintenanceDiscount("[relativeAmount]% maintenance costs", UniqueTarget.Unit, UniqueTarget.Global,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),
    UnitUpgradeCost("[relativeAmount]% Gold cost of upgrading", UniqueTarget.Unit, UniqueTarget.Global,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),

    // Gains from battle
    DamageUnitsPlunder("Earn [amount]% of the damage done to [combatantFilter] units as [stockpile]", UniqueTarget.Unit, UniqueTarget.Global),
    CaptureCityPlunder("Upon capturing a city, receive [amount] times its [stat] production as [stockpile] immediately", UniqueTarget.Unit, UniqueTarget.Global),
    KillUnitPlunder("Earn [amount]% of killed [mapUnitFilter] unit's [costOrStrength] as [stockpile]", UniqueTarget.Unit, UniqueTarget.Global,
        docDescription = NUCLEAR_EXCLUSION_EXPLANATION),
    KillUnitPlunderNearCity("Earn [amount]% of [mapUnitFilter] unit's [costOrStrength] as [stockpile] when killed within 4 tiles of a city following this religion", UniqueTarget.FollowerBelief,
        docDescription = NUCLEAR_EXCLUSION_EXPLANATION),
    KillUnitCapture("May capture killed [mapUnitFilter] units", UniqueTarget.Unit,
        docDescription = NUCLEAR_EXCLUSION_EXPLANATION),
    PostCombatRandomPromotion("Replaced by a random promotion from [promotionList] after combat", UniqueTarget.Unit),

    // XP
    FlatXPGain("[amount] XP gained from combat", UniqueTarget.Unit, UniqueTarget.Global),
    PercentageXPGain("[relativeAmount]% XP gained from combat", UniqueTarget.Unit, UniqueTarget.Global,
        docDescription = MULTIPLICATIVE_BONUS_EXPLANATION),
    GreatPersonFromCombat("Can be earned through combat", UniqueTarget.Unit),
    GreatPersonEarnedFaster("[greatPerson] is earned [relativeAmount]% faster", UniqueTarget.Unit, UniqueTarget.Global),

    // Invisibility
    Invisible("Invisible to others", UniqueTarget.Unit),
    InvisibleToNonAdjacent("Invisible to non-adjacent units", UniqueTarget.Unit),
    CanSeeInvisibleUnits("Can see invisible [mapUnitFilter] units", UniqueTarget.Unit),

    RuinsUpgrade("May upgrade to [unit] through ruins-like effects", UniqueTarget.Unit),
    CanUpgrade("Can upgrade to [unit]", UniqueTarget.Unit),

    DestroysImprovementUponAttack("Destroys tile improvements when attacking", UniqueTarget.Unit),

    // Movement - The following block gets cached in MapUnit for faster getMovementCostBetweenAdjacentTiles
    CannotMove("Cannot move", UniqueTarget.Unit),
    DoubleMovementOnTerrain("Double movement in [terrainFilter]", UniqueTarget.Unit),
    AllTilesCost1Move("All tiles cost 1 movement", UniqueTarget.Unit),
    CanMoveOnWater("May travel on Water tiles without embarking", UniqueTarget.Unit),
    CanPassImpassable("Can pass through impassable tiles", UniqueTarget.Unit),
    /** CvUnit::canCrossMountains (V:CvUnit.cpp:18725, read at V:CvUnit.cpp:4751) of PROMOTION_CHASQUI_TRAINING's CanCrossMountains: the unit may enter the impassable tiles of that terrain */
    CanPassImpassableTerrain("Can pass through impassable [terrainName] tiles", UniqueTarget.Unit),
    IgnoresTerrainCost("Ignores terrain cost", UniqueTarget.Unit),
    IgnoresZOC("Ignores Zone of Control", UniqueTarget.Unit, UniqueTarget.Global),
    IgnoresZocVpPromotion("Ignores Zone of Control from VP promotion", UniqueTarget.Unit,
        docDescription = "VP 5.4.8 CvUnit::IsIgnoreZOC applies the IgnoreZOC promotion flag. Only with the ModConstants `ignoreZocPromotionMappingLikeVp`."),
    RoughTerrainPenalty("Rough terrain penalty", UniqueTarget.Unit),
    CanEnterIceTiles("Can enter ice tiles", UniqueTarget.Unit),
    CannotEmbark("Cannot embark", UniqueTarget.Unit),
    CannotEnterOcean("Cannot enter ocean tiles", UniqueTarget.Unit),
    /** VP 5.4.8 CvUnit::canEnterTerrain checks feature and terrain impassability from promotions. */
    CannotEnterFilteredTile("Cannot enter [tileFilter] tiles", UniqueTarget.Unit, UniqueTarget.Global),
    CanEnterForeignTiles("May enter foreign tiles without open borders", UniqueTarget.Unit),
    CanEnterForeignTilesButLosesReligiousStrength("May enter foreign tiles without open borders, but loses [amount] religious strength each turn it ends there", UniqueTarget.Unit),
    ReducedDisembarkCost("[nonNegativeAmount] Movement point cost to disembark", UniqueTarget.Global, UniqueTarget.Unit),
    ReducedEmbarkCost("[nonNegativeAmount] Movement point cost to embark", UniqueTarget.Global, UniqueTarget.Unit),
    // These affect movement as Nation uniques
    ForestsAndJunglesAreRoads("All units move through Forest and Jungle Tiles in friendly territory as if they have roads. These tiles can be used to establish City Connections upon researching the Wheel.", UniqueTarget.Nation),
    IgnoreHillMovementCost("Units ignore terrain costs when moving into any tile with Hills", UniqueTarget.Nation),

    CannotBeBarbarian("Never appears as a Barbarian unit", UniqueTarget.Unit, flags = UniqueFlag.setOfHiddenToUsers),

    ReligiousUnit("Religious Unit", UniqueTarget.Unit),
    SpaceshipPart("Spaceship part", UniqueTarget.Unit, UniqueTarget.Building), // Should be deprecated in the near future
    TakeReligionOverBirthCity("Takes your religion over the one in their birth city", UniqueTarget.Unit),

    // Hurried means: sped up using great engineer/scientist ability, so this is in some sense a unit unique that should be here
    CannotBeHurried("Cannot be hurried", UniqueTarget.Building, UniqueTarget.Tech),
    GreatPerson("Great Person - [comment]", UniqueTarget.Unit),
    GPPointPool("Is part of Great Person group [comment]", UniqueTarget.Unit,
        docDescription = "Great people in the same group increase teach other's costs when gained. Gaining one will make all others in the same group cost more GPP."),

    //endregion

    ///////////////////////////////////////// region 05 UNIT ACTION MODIFIERS /////////////////////////////////////////

    UnitActionConsumeUnit("by consuming this unit", UniqueTarget.UnitActionModifier),
    UnitActionMovementCost("for [amount] movement", UniqueTarget.UnitActionModifier,
        docDescription = "Will consume up to [amount] of Movement to execute"),
    UnitActionMovementCostAll("for all movement", UniqueTarget.UnitActionModifier,
        docDescription = "Will consume all Movement to execute"),
    UnitActionMovementCostRequired("requires [nonNegativeAmount] movement", UniqueTarget.UnitActionModifier,
        docDescription = "Requires [nonNegativeAmount] of Movement to execute. Unit's Movement is rounded up"),
    UnitActionStatsCost("costs [stats] stats", UniqueTarget.UnitActionModifier,
        docDescription = "A positive Integer value will be subtracted from your stock. Food and Production will be removed from Closest City's current stock"),
    /** @see CostsResources */
    UnitActionStockpileCost("costs [amount] [stockpiledResource]", UniqueTarget.UnitActionModifier,
        docDescription = "A positive Integer value will be subtracted from your stock. Do not confuse with \"Costs [amount] [stockpiledResource]\" (uppercase 'C') for Improvements, Buildings, and Units."),
    UnitActionRemovingPromotion("removing the [promotion] promotion/status", UniqueTarget.UnitActionModifier,
        docDescription = "Removes the promotion/status from the unit -" +
                " this is not a cost, units will be able to activate the action even without the promotion/status. " +
                "To limit, use <with the [promotion] promotion> conditional"),
    UnitActionOnce("once", UniqueTarget.UnitActionModifier),
    UnitActionLimitedTimes("[positiveAmount] times", UniqueTarget.UnitActionModifier),
    UnitActionExtraLimitedTimes("[nonNegativeAmount] additional time(s)", UniqueTarget.UnitActionModifier),
    UnitActionAfterWhichConsumed("after which this unit is consumed", UniqueTarget.UnitActionModifier),

    // endregion

    ///////////////////////////////////////// region 06 TILE UNIQUES /////////////////////////////////////////

    // Resources: the monopoly effects go into the resource's `globalMonopolyUniques` and `strategicMonopolyUniques` (they apply while the civilization has that monopoly),
    // together with the existing `[relativeAmount]% [stat] [cityFilter]`, `[relativeAmount]% Golden Age length` and the combat uniques
    MonopolyTileYield("[stats] from each tile with this resource", UniqueTarget.Resource,
        docDescription = "Only in `globalMonopolyUniques` and `strategicMonopolyUniques`: added to every tile of the civilization that has the resource, while it has the monopoly " +
            "(Vox Populi's `Resource_YieldChangeFromMonopoly`; `MonopolyFlatBonus` is added to every positive stat)"),
    MonopolyHappiness("[amount] Happiness from a global monopoly", UniqueTarget.Resource,
        docDescription = "Only in `globalMonopolyUniques`: local happiness that every copy-owning civilization with the monopoly gets (the original's `MonopolyHappiness`; " +
            "`MonopolyFlatBonus` is added)"),
    ResourceProductionCost("[relativeAmount]% Production of [baseUnitFilter] units in cities with this resource", UniqueTarget.Resource,
        docDescription = "Vox Populi's `Resource_UnitCombatProductionCostModifiersLocal` (option `RESOURCES_PRODUCTION_COST_MODIFIERS`: Ivory against Siege, V:CvCity.cpp:11422-11452). " +
            "The amount is the change of the production cost, as in the original: -15 makes matching units 15% cheaper in a city that has the resource (whole numbers, after the other cost rules). " +
            "The modifier `<before the [era]>` is compared with the era of the unit's technology (the current era of the civilization for a unit without one), not with the era of the civilization"),
    ResourceWonderProduction("[relativeAmount]% Production of Wonders in cities with this resource", UniqueTarget.Resource,
        docDescription = "Vox Populi's `Resources.WonderProductionMod` (Marble, Stone), until `WonderProductionModObsoleteEra` (V:CvCity.cpp:18351-18416): added to the production " +
            "of a wonder in a city that has the resource. The modifier `<before the [era]>` is compared with the era of the wonder's technology (no limit for a wonder without one), " +
            "not with the era of the civilization"),

    // Improvements
    ImprovementStatsOnRoute("[stats] if a trade route crosses this tile on a [improvementName]", UniqueTarget.Improvement,
        docDescription = "Vox Populi's `Improvement_RouteYieldChanges`: the improvement gives the stats while a trade route of any civilization passes over the tile along a road or " +
            "a railroad (name the route's improvement: `Road` or `Railroad`; the railroad's row is read instead of the road's from the fourth era of the civilization the yield is for, " +
            "V:CvPlot.cpp:10733-10742). What the original also gives for a road or railroad that connects a city to the capital (V:CvPlot.cpp:10744-10760) is not read here"),

    // Natural wonders
    NaturalWonderNeighborCount("Must be adjacent to [amount] [simpleTerrain] tiles", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    NaturalWonderNeighborsRange("Must be adjacent to [amount] to [amount] [simpleTerrain] tiles", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    NaturalWonderSmallerLandmass("Must not be on [amount] largest landmasses", UniqueTarget.Terrain, UniqueTarget.Resource, flags = UniqueFlag.setOfHiddenToUsers),
    NaturalWonderLargerLandmass("Must be on [amount] largest landmasses", UniqueTarget.Terrain, UniqueTarget.Resource, flags = UniqueFlag.setOfHiddenToUsers),
    NaturalWonderLatitude("Occurs on latitudes from [amount] to [amount] percent of distance equator to pole", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    NaturalWonderGroups("Occurs in groups of [amount] to [amount] tiles", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    NaturalWonderConvertNeighbors("Neighboring tiles will convert to [baseTerrain/terrainFeature]", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers,
        docDescription = "Supports conditionals that need only a Tile as context and nothing else, like `<with [n]% chance>`, and applies them per neighbor." +
            "\nIf your mod renames Coast or Lakes, do not use this with one of these as parameter, as the code preventing artifacts won't work."),
    GrantsStatsToFirstToDiscover("Grants [stats] to the first civilization to discover it", UniqueTarget.Terrain),

    // General terrain
    DamagesContainingUnits("Units ending their turn on this terrain take [amount] damage", UniqueTarget.Terrain, flags = UniqueFlag.setOfNoConditionals),
    TerrainGrantsPromotion("Grants [promotion] ([comment]) to adjacent [mapUnitFilter] units for the rest of the game", UniqueTarget.Terrain),
    GrantsCityStrength("[amount] Strength for cities built on this terrain", UniqueTarget.Terrain),
    ProductionBonusWhenRemoved("Provides a one-time bonus of [stats] to the closest city when cut down", UniqueTarget.Terrain, flags = setOf(UniqueFlag.AcceptsSpeedModifier, UniqueFlag.AcceptsGameProgressModifier)),
    Vegetation("Vegetation", UniqueTarget.Terrain, UniqueTarget.Improvement),  // Improvement included because use as tileFilter works

    StatsWhileInBorders("[stats] while this tile is in your borders", UniqueTarget.Terrain,
        docDescription = "Civilization-wide stats for each tile with this terrain inside the borders of one of your cities, whether it is worked or not " +
            "(the original's in-border happiness of Old Faithful and the Fountain of Youth)"),

    TileProvidesYieldWithoutPopulation("Tile provides yield without assigned population", UniqueTarget.Terrain, UniqueTarget.Improvement),
    NullifyYields("Nullifies all other stats this tile provides", UniqueTarget.Terrain),
    RestrictedBuildableImprovements("Only [improvementFilter] improvements may be built on this tile", UniqueTarget.Terrain),

    BlocksLineOfSightAtSameElevation("Blocks line-of-sight from tiles at same elevation", UniqueTarget.Terrain),
    VisibilityElevation("Has an elevation of [amount] for visibility calculations", UniqueTarget.Terrain),
    BlocksLineOfSightExtraElevation("Blocks line-of-sight as if [amount] elevation higher", UniqueTarget.Terrain,
        docDescription = "Added to the elevation of this tile when it hides the tiles behind it and when it is looked at, but not to the elevation " +
            "of a unit standing on it or to what counts for the ring just beyond a unit's sight range " +
            "(the see-through level of a feature in the original, CvPlot::seeThroughLevel). " +
            "\"Blocks line-of-sight from tiles at same elevation\" is the same with 1"),

    OverrideFertility("Always Fertility [amount] for Map Generation", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    AddFertility("[amount] to Fertility for Map Generation", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),

    RegionRequirePercentSingleType("A Region is formed with at least [fraction]% [simpleTerrain] tiles, with priority [amount]", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    RegionRequirePercentTwoTypes("A Region is formed with at least [fraction]% [simpleTerrain] tiles and [simpleTerrain] tiles, with priority [amount]",
        UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    RegionRequireFirstLessThanSecond("A Region can not contain more [simpleTerrain] tiles than [simpleTerrain] tiles", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    RegionRequireFirstBelowShareOfSecond("A Region can not contain more [simpleTerrain] tiles than [fraction]% of its [simpleTerrain] tiles",
        UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    RegionTwoTypesMinimumOwnShare("A Region formed by two types needs at least [fraction]% tiles of this type", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    IgnoreBaseTerrainForRegion("Base Terrain on this tile is not counted for Region determination", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    RegionExtraResource("Starts in regions of this type receive an extra [resource]", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    BlocksResources("Never receives any resources", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    ChangesTerrain("Becomes [terrainName] when adjacent to [terrainFilter]", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),

    HasQuality("Considered [terrainQuality] when determining start locations", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),

    NoNaturalGeneration("Doesn't generate naturally", UniqueTarget.Terrain, UniqueTarget.Resource, flags = UniqueFlag.setOfHiddenToUsers),
    TileGenerationConditions("Occurs at temperature between [fraction] and [fraction] and humidity between [fraction] and [fraction]",
        UniqueTarget.Terrain, UniqueTarget.Resource, flags = UniqueFlag.setOfHiddenToUsers),
    OccursInChains("Occurs in chains at high elevations", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    OccursInGroups("Occurs in groups around high elevations", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),
    MajorStrategicFrequency("Every [amount] tiles with this terrain will receive a major deposit of a strategic resource.", UniqueTarget.Terrain, flags = UniqueFlag.setOfHiddenToUsers),

    RareFeature("Rare feature", UniqueTarget.Terrain),

    DestroyableByNukesChance("[amount]% Chance to be destroyed by nukes", UniqueTarget.Terrain),

    FreshWater(Constants.freshWater, UniqueTarget.Terrain),
    RoughTerrain("Rough terrain", UniqueTarget.Terrain),
    CoastalWater("Coastal Water", UniqueTarget.Terrain, docDescription =
        "Marks water tiles as Coast - all other water tiles count as Ocean. These distinctions are relevant e.g. for map generator or the ability to navigate here.\n" +
        "Note that terrain filters do not recognize this distinction, filtering for \"Coast\" or \"Ocean\" will only look for a terrain of that name.\n" +
        "Also note that for compatibility reasons, terrains named \"Coast\" are assuned to have this Unique even if it's missing. This may be removed in a future version.\n" +
        "A tile marked this way marks adjacent land tiles as \"Coastal\", so they fulfill the terrain filter, and cities built there can build ships, Harbor, etc."),

    ExcludedFromMapEditor("Excluded from map editor", UniqueTarget.Terrain, UniqueTarget.Improvement, UniqueTarget.Resource, UniqueTarget.Nation, flags = UniqueFlag.setOfHiddenToUsers),

    /////// Resource uniques
    ResourceAmountOnTiles("Deposits in [tileFilter] tiles always provide [amount] resources", UniqueTarget.Resource),
    CityStateOnlyResource("Can only be created by Mercantile City-States", UniqueTarget.Resource),
    UniqueLuxuryForCivilization("Unique Luxury for [civFilter]", UniqueTarget.Resource),
    Stockpiled("Stockpiled", UniqueTarget.Resource,
        docDescription = "This resource is accumulated each turn, rather than having a set of producers and consumers at a given moment." +
                "The current stockpiled amount can be affected with trigger uniques."),
    CityResource("City-level resource", UniqueTarget.Resource, docDescription = "This resource is calculated on a per-city level rather than a per-civ level"),
    CannotBeTraded("Cannot be traded", UniqueTarget.Resource),
    NotShownOnWorldScreen("Not shown on world screen", UniqueTarget.Resource, UniqueTarget.Promotion, flags = UniqueFlag.setOfHiddenToUsers),

    ResourceWeighting("Generated with weight [amount]", UniqueTarget.Resource, flags = UniqueFlag.setOfHiddenToUsers,
        docDescription = "The probability for this resource to be chosen is (this resource weight) / (sum weight of all eligible resources). " +
                "Resources without a unique are given weight `1`"),
    MinorDepositWeighting("Minor deposits generated with weight [amount]", UniqueTarget.Resource, flags = UniqueFlag.setOfHiddenToUsers,
        docDescription = "The probability for this resource to be chosen is (this resource weight) / (sum weight of all eligible resources). " +
                "Resources without a unique are not generated as minor deposits."),
    LuxuryWeightingForCityStates("Generated near City States with weight [amount]", UniqueTarget.Resource, flags = UniqueFlag.setOfHiddenToUsers,
        docDescription = "The probability for this resource to be chosen is (this resource weight) / (sum weight of all eligible resources). " +
                "Only assignable to luxuries, resources without a unique are given weight `1`"),
    LuxurySpecialPlacement("Special placement during map generation", UniqueTarget.Resource, flags = UniqueFlag.setOfHiddenToUsers),
    ResourceFrequency("Generated on every [amount] tiles", UniqueTarget.Resource, flags = UniqueFlag.setOfHiddenToUsers),
    StrategicBalanceResource("Guaranteed with Strategic Balance resource option", UniqueTarget.Resource),
    AiWillSellAt("AI will sell at [amount] Gold", UniqueTarget.Resource, flags = UniqueFlag.setOfHiddenToUsers),
    AiWillBuyAt("AI will buy at [amount] Gold", UniqueTarget.Resource, flags = UniqueFlag.setOfHiddenToUsers),

    ////// Improvement uniques
    ImprovementBuildableByFreshWater("Can also be built on tiles adjacent to fresh water", UniqueTarget.Improvement),
    ImprovementStatsOnTile("[stats] from [tileFilter] tiles", UniqueTarget.Improvement),
    ImprovementStatsForAdjacencies("[stats] for each adjacent [tileFilter]", UniqueTarget.Improvement),
    ImprovementStatsPerAdjacent("[stats] from every [positiveAmount] adjacent [tileFilter]", UniqueTarget.Improvement,
        docDescription = "Each matching adjacent tile counts as the stats divided by the number; all such uniques of the improvement are added up and the sum is cut off at the whole number of each stat " +
            "(the original's `Improvement_YieldPerXAdjacentImprovement` and `..._YieldPerXAdjacentTerrain`, CvPlot::ComputeFractionalYieldFromAdjacentImprovement)"),
    EnsureMinimumStats("Ensures a minimum tile yield of [stats]", UniqueTarget.Improvement), // City center

    CanBuildOutsideBorders("Can be built outside your borders", UniqueTarget.Improvement),
    CanBuildInCityStateTerritory("Can only be built in City-State territory", UniqueTarget.Improvement),
    CanBuildJustOutsideBorders("Can be built just outside your borders", UniqueTarget.Improvement),
    NoAdjacentSameImprovement("Cannot be built adjacent to another of this improvement", UniqueTarget.Improvement,
        docDescription = "Also blocks an adjacent construction of the same improvement. Existing improvements are not removed."),
    CanOnlyBeBuiltOnTile("Can only be built on [tileFilter] tiles", UniqueTarget.Improvement),
    CannotBuildOnTile("Cannot be built on [tileFilter] tiles", UniqueTarget.Improvement),
    CanOnlyImproveResource("Can only be built to improve a resource", UniqueTarget.Improvement),
    BuildableOnAnyResource("Can be built on tiles with any resource", UniqueTarget.Improvement,
        docDescription = "Exempts the improvement from the rule of `improvementsOnResourcesLikeCivV` (Improvements.BuildableOnResources of Civ V)"),
    SiphonsLuxuriesFromCityState("Provides [positiveAmount] untradable copies of each Luxury resource connected by this City-State to the builder", UniqueTarget.Improvement),
    NoFeatureRemovalNeeded("Does not need removal of [terrainFeature]", UniqueTarget.Improvement),
    RemovesFeaturesIfBuilt("Removes removable features when built", UniqueTarget.Improvement),

    DefensiveBonus("Gives a defensive bonus of [relativeAmount]%", UniqueTarget.Improvement, 
        docDescription = "Does not accept unit-based conditionals"),
    ImprovementMaintenance("Costs [amount] [stat] per turn when in your territory", UniqueTarget.Improvement), // Roads
    ImprovementAllMaintenance("Costs [amount] [stat] per turn", UniqueTarget.Improvement), // Roads
    DamagesAdjacentEnemyUnits("Adjacent enemy units ending their turn take [amount] damage", UniqueTarget.Improvement),

    BlocksVpFollowUpDamage("Blocks follow-up damage from VP promotions", UniqueTarget.Improvement,
        docDescription = "Marks a VP NoFollowUp improvement for splash and on-kill damage. Content closure must add this to the appropriate improvements; city and territory checks are separate."),
    GreatImprovement("Great Improvement", UniqueTarget.Improvement),
    IsAncientRuinsEquivalent("Provides a random bonus when entered", UniqueTarget.Improvement),
    IsBarbarianCampEquivalent("Marks a barbarian camp", UniqueTarget.Improvement, flags = UniqueFlag.setOfHiddenToUsers,
        docDescription = "When several barbarian camp improvements are available, each new camp chooses one randomly."),

    Unpillagable("Unpillagable", UniqueTarget.Improvement),
    PillageYieldRandom("Pillaging this improvement yields approximately [stats]", UniqueTarget.Improvement, flags = setOf(UniqueFlag.AcceptsSpeedModifier, UniqueFlag.AcceptsGameProgressModifier)),
    PillageYieldFixed("Pillaging this improvement yields [stats]", UniqueTarget.Improvement, flags = setOf(UniqueFlag.AcceptsSpeedModifier, UniqueFlag.AcceptsGameProgressModifier)),
    DestroyedWhenPillaged("Destroyed when pillaged", UniqueTarget.Improvement),
    Irremovable("Irremovable", UniqueTarget.Improvement),
    AutomatedUnitsWillNotReplace("Will not be replaced by automated units", UniqueTarget.Improvement),
    ImprovesResources("Improves [resourceFilter] resource in this tile", UniqueTarget.Improvement, flags = UniqueFlag.setOfNoConditionals,
        docDescription = "This is offered as an alternative to the improvedBy field of a resource." +
            " The result will be cached within the resource definition when loading a game, without knowledge about terrain, cities, civs, units or time." +
            " Therefore, most conditionals will not work, only those **not** dependent on game state."),
    //endregion

    /////////////////////////////////// region 07 PERSONALITY UNIQUES ////////////////////////////////////////

    WillNotBuild("Will not build [baseUnitFilter/buildingFilter]", UniqueTarget.Personality),
    PersonalityAiWeight("[relativeAmount]% weight to [baseUnitFilter/buildingFilter] for AI decisions", UniqueTarget.Personality,
        flags = UniqueFlag.setOfHiddenToUsers),
    //endregion

    ///////////////////////////////////////// region 08 CONDITIONALS /////////////////////////////////////////


    /////// game conditionals
    ConditionalEveryTurns("every [positiveAmount] turns", UniqueTarget.Conditional),
    ConditionalBeforeTurns("before turn number [nonNegativeAmount]", UniqueTarget.Conditional),
    ConditionalAfterTurns("after turn number [nonNegativeAmount]", UniqueTarget.Conditional),
    ConditionalSpeed("on [speed] game speed", UniqueTarget.Conditional),
    ConditionalDifficulty("on [difficulty] difficulty", UniqueTarget.Conditional),
    ConditionalDifficultyOrHigher("on [difficulty] difficulty or higher", UniqueTarget.Conditional),
    ConditionalDifficultyOrLower("on [difficulty] difficulty or lower", UniqueTarget.Conditional),
    ConditionalVictoryEnabled("when [victoryType] Victory is enabled", UniqueTarget.Conditional),
    ConditionalVictoryDisabled("when [victoryType] Victory is disabled", UniqueTarget.Conditional),
    ConditionalReligionEnabled("when religion is enabled", UniqueTarget.Conditional),
    ConditionalReligionDisabled("when religion is disabled", UniqueTarget.Conditional),
    ConditionalEspionageEnabled("when espionage is enabled", UniqueTarget.Conditional),
    ConditionalEspionageDisabled("when espionage is disabled", UniqueTarget.Conditional),
    ConditionalNuclearWeaponsEnabled("when nuclear weapons are enabled", UniqueTarget.Conditional),
    ConditionalNuclearWeaponsDisabled("when nuclear weapons are disabled", UniqueTarget.Conditional),
    ConditionalResolutionInEffect("when the [resolution] resolution is in effect", UniqueTarget.Conditional,
        docDescription = "True while the World Congress has the resolution enacted"),

    /////// general conditionals
    ConditionalChance("with [nonNegativeAmount]% chance", UniqueTarget.Conditional),
    ConditionalTutorialsEnabled("if tutorials are enabled", UniqueTarget.Conditional, flags = UniqueFlag.setOfHiddenToUsers), // Hidden as no translations needed for now
    ConditionalTutorialCompleted("if tutorial [comment] is completed", UniqueTarget.Conditional, flags = UniqueFlag.setOfHiddenToUsers), // Hidden as no translations needed for now

    /////// civ conditionals
    ConditionalCivFilter("for [civFilter] Civilizations", UniqueTarget.Conditional),
    ConditionalWar("when at war", UniqueTarget.Conditional),
    ConditionalNotWar("when not at war", UniqueTarget.Conditional),
    ConditionalGoldenAge("during a Golden Age", UniqueTarget.Conditional),
    ConditionalNotGoldenAge("when not in a Golden Age", UniqueTarget.Conditional),
    ConditionalWLTKD("during We Love The King Day", UniqueTarget.Conditional),

    ConditionalHappy("while the empire is happy", UniqueTarget.Conditional),
    
    ConditionalDuringEra("during the [era]", UniqueTarget.Conditional),
    ConditionalBeforeEra("before the [era]", UniqueTarget.Conditional),
    ConditionalStartingFromEra("starting from the [era]", UniqueTarget.Conditional),
    ConditionalIfStartingInEra("if starting in the [era]", UniqueTarget.Conditional),

    ConditionalFirstCivToResearch("if no other Civilization has researched this", UniqueTarget.Conditional),
    ConditionalTech("after discovering [techFilter]", UniqueTarget.Conditional),
    ConditionalNoTech("before discovering [techFilter]", UniqueTarget.Conditional),
    ConditionalWhileResearching("while researching [techFilter]", UniqueTarget.Conditional,
        docDescription = "This condition is fulfilled while the technology is actively being researched (it is the one research points are added to)"),

    ConditionalFirstCivToAdopt("if no other Civilization has adopted this", UniqueTarget.Conditional),
    ConditionalNoCivAdopted("if no Civilization has adopted [policy/belief]", UniqueTarget.Conditional),
    ConditionalAfterPolicyOrBelief("after adopting [policy/belief]", UniqueTarget.Conditional),
    ConditionalBeforePolicyOrBelief("before adopting [policy/belief]", UniqueTarget.Conditional),
    ConditionalPopularWithAll("when Popular with all other major civilizations", UniqueTarget.Conditional,
        docDescription = "True while this civilization's influence level is at least Popular over every other living major civilization (the Citizen Earth Protocol is shown from then on, V:CvPlayer.cpp:14877-14891)"),
    ConditionalInfluentialWithAll("when Influential with all other major civilizations", UniqueTarget.Conditional,
        docDescription = "True while this civilization is Influential over every other living major civilization (V:CvPlayer.cpp:14896-14903)"),
    ConditionalContentIdeology("while following an ideology with a content populace", UniqueTarget.Conditional,
        docDescription = "True while this civilization follows an ideology and the public opinion of its people is Content (V:CvPlayer.cpp:14905-14919)"),
    ConditionalTierThreeTenets("with at least [positiveAmount] level 3 tenets", UniqueTarget.Conditional,
        docDescription = "True while this civilization has adopted that many level 3 tenets of its ideology (V:CvPlayer.cpp:14920-14928)"),

    ConditionalBeforePantheon("before founding a Pantheon", UniqueTarget.Conditional),
    ConditionalAfterPantheon("after founding a Pantheon", UniqueTarget.Conditional),
    ConditionalBeforeReligion("before founding a religion", UniqueTarget.Conditional),
    ConditionalAfterReligion("after founding a religion", UniqueTarget.Conditional),
    ConditionalBeforeEnhancingReligion("before enhancing a religion", UniqueTarget.Conditional),
    ConditionalAfterEnhancingReligion("after enhancing a religion", UniqueTarget.Conditional),
    ConditionalAfterGeneratingGreatProphet("after generating a Great Prophet", UniqueTarget.Conditional),

    ConditionalBuildingBuilt("if [buildingFilter] is constructed", UniqueTarget.Conditional),
    ConditionalBuildingNotBuilt("if [buildingFilter] is not constructed", UniqueTarget.Conditional),
    ConditionalBuildingBuiltAll("if [buildingFilter] is constructed in all [cityFilter] cities", UniqueTarget.Conditional),
    ConditionalBuildingBuiltAmount("if [buildingFilter] is constructed in at least [positiveAmount] of [cityFilter] cities", UniqueTarget.Conditional),
    ConditionalBuildingBuiltByAnybody("if [buildingFilter] is constructed by anybody", UniqueTarget.Conditional),
    ConditionalBuildingNotBuiltByAnybody("if [buildingFilter] is not constructed by anybody", UniqueTarget.Conditional),

    ConditionalWithResource("with [resource]", UniqueTarget.Conditional),
    ConditionalWithoutResource("without [resource]", UniqueTarget.Conditional),
    ConditionalGlobalMonopoly("with a global monopoly of [resource]", UniqueTarget.Conditional,
        docDescription = "True while the civilization has a global monopoly of the resource (more than half of the copies on the map for a luxury, V:CvPlayer.cpp:39139-39232)"),
    ConditionalStrategicMonopoly("with a strategic monopoly of [resource]", UniqueTarget.Conditional,
        docDescription = "True while the civilization has a strategic monopoly of the resource (more than a quarter of the copies on the map)"),
    ConditionalOnTradeRoute("on tiles of trade routes and their cities", UniqueTarget.Conditional,
        docDescription = "True for a tile or city that the path of a trade route of any civilization passes over (Vox Populi's Inca, `TRAIT_GREAT_ANDEAN_ROAD`, " +
            "V:CvPlot.cpp:10955-10975: IsTradeUnitRoute; the original also counts tiles of a road that connects a city to the capital, which is not read here)"),

    // Supports also stockpileable resources (Gold, Faith, Culture, Science)
    ConditionalWhenAboveAmountStatResource("when above [amount] [stat/resource]", UniqueTarget.Conditional, flags = setOf(UniqueFlag.AcceptsSpeedModifier)),
    ConditionalWhenBelowAmountStatResource("when below [amount] [stat/resource]", UniqueTarget.Conditional, flags = setOf(UniqueFlag.AcceptsSpeedModifier)),
    ConditionalWhenBetweenStatResource("when between [amount] and [amount] [stat/resource]", UniqueTarget.Conditional, flags = setOf(UniqueFlag.AcceptsSpeedModifier),
        docDescription = "'Between' is inclusive - so 'between 1 and 5' includes 1 and 5."),

    /////// city conditionals
    ConditionalInThisCity("in this city", UniqueTarget.Conditional),
    ConditionalCityFilter("in [cityFilter] cities", UniqueTarget.Conditional),
    ConditionalCityConnected("in cities connected to the capital", UniqueTarget.Conditional),
    ConditionalCityReligion("in cities with a [religionFilter] religion", UniqueTarget.Conditional),
    ConditionalCityNotReligion("in cities not following a [religionFilter] religion", UniqueTarget.Conditional),
    ConditionalCityMajorReligion("in cities with a major religion", UniqueTarget.Conditional),
    ConditionalCityEnhancedReligion("in cities with an enhanced religion", UniqueTarget.Conditional),
    ConditionalCityThisReligion("in cities following our religion", UniqueTarget.Conditional),
    ConditionalCityWithBuilding("in cities with a [buildingFilter]", UniqueTarget.Conditional),
    ConditionalCityWithoutBuilding("in cities without a [buildingFilter]", UniqueTarget.Conditional),
    ConditionalPopulationFilter("in cities with at least [positiveAmount] [populationFilter]", UniqueTarget.Conditional),
    ConditionalExactPopulationFilter("in cities with [nonNegativeAmount] [populationFilter]", UniqueTarget.Conditional),
    ConditionalBetweenPopulationFilter("in cities with between [amount] and [amount] [populationFilter]", UniqueTarget.Conditional,
        docDescription = "'Between' is inclusive - so 'between 1 and 5' includes 1 and 5."),
    ConditionalBelowPopulationFilter("in cities with less than [amount] [populationFilter]", UniqueTarget.Conditional),
    ConditionalWhenGarrisoned("with a garrison", UniqueTarget.Conditional),

    /////// unit conditionals
    ConditionalOurUnit("for [mapUnitFilter] units", UniqueTarget.Conditional),
    ConditionalOurUnitOnUnit("when [mapUnitFilter]", UniqueTarget.Conditional), // Same but for the unit itself
    ConditionalUnitWithPromotion("for units with [promotion]", UniqueTarget.Conditional, docDescription = "Also applies to units with temporary status"),
    ConditionalUnitWithoutPromotion("for units without [promotion]", UniqueTarget.Conditional, docDescription = "Also applies to units with temporary status"),
    ConditionalVsCity("vs cities", UniqueTarget.Conditional),
    ConditionalVsUnits("vs [mapUnitFilter] units", UniqueTarget.Conditional),
    ConditionalVsCombatant("vs [combatantFilter]", UniqueTarget.Conditional),
    ConditionalVsLargerCiv("when fighting units from a Civilization with more Cities than you", UniqueTarget.Conditional),
    ConditionalAttacking("when attacking", UniqueTarget.Conditional),
    ConditionalDefending("when defending", UniqueTarget.Conditional),
    /** VP 5.4.8 CvUnit::GetMaxRangedCombatStrength: `GetRangedAttackModifier` (UnitPromotions.RangedAttackModifier) is added only when the unit attacks (bAttacking), also on interceptions and air attacks. */
    ConditionalRangedAttack("when making a ranged attack", UniqueTarget.Conditional,
        docDescription = "True while a unit that has a ranged strength attacks (a unit, a city, or an interception by an air unit). Not true for a city's own strike or while defending."),
    ConditionalMeleeAttack("when making a melee attack", UniqueTarget.Conditional,
        docDescription = "True while a unit without ranged strength attacks, not while defending."),
    /** VP 5.4.8 CvUnit::GetMaxAttackStrength / GetMaxRangedCombatStrength: `attackFullyHealedModifier` (UnitPromotions.AttackFullyHealedMod) when the defender has no damage. */
    ConditionalVsFullyHealed("vs fully healed units", UniqueTarget.Conditional,
        docDescription = "True while a unit attacks a unit that has all its hit points. Never true against a city or while defending."),
    /** VP 5.4.8 CvUnit::GetMaxAttackStrength (damage < maximum / 2) and GetMaxRangedCombatStrength (damage < (maximum + 1) / 2): `attackAbove50HealthModifier` (UnitPromotions.AttackAbove50HealthMod). */
    ConditionalVsAboveHalfHealth("vs units above half health", UniqueTarget.Conditional,
        docDescription = "True while a unit attacks a unit whose lost hit points are below half of its maximum (rounded down for a melee attacker, up for a ranged one). Never true against a city or while defending."),
    /** VP 5.4.8 CvUnit::GetMaxAttackStrength / GetMaxRangedCombatStrength: `attackBelow50HealthModifier` (UnitPromotions.AttackBelowEqual50HealthMod), the case that is not [ConditionalVsAboveHalfHealth]. */
    ConditionalVsHalfHealthOrBelow("vs units at or below half health", UniqueTarget.Conditional,
        docDescription = "True while a unit attacks a unit that is not above half health (see `vs units above half health`). Never true against a city or while defending."),
    ConditionalFightingInTiles("when fighting in [tileFilter] tiles", UniqueTarget.Conditional),
    /** VP 5.4.8 UnitPromotions.RoughFromMod (CvUnit.m_iExtraRoughFromPercent, V:CvUnit.cpp:28222): added to the melee generic modifier on the battle plot
     *  (V:CvUnit.cpp:16403-16405) and to ranged strength on the unit's own plot (V:CvUnit.cpp:17526-17528) while that plot is rough ground. */
    ConditionalFromRoughGround("when fighting from rough ground", UniqueTarget.Conditional,
        docDescription = "Evaluated by combat only with the ModConstants switch `promotionRoughFromLikeVp`; never true otherwise. True while the plot the fight is " +
            "taken from is Vox Populi's rough ground (see-through level above 2): the attacked tile for melee, a ranged attacker's own tile. Never true when attacking a city in melee."),
    ConditionalForeignContinent("on foreign continents", UniqueTarget.Conditional),
    ConditionalAdjacentUnit("when adjacent to a [mapUnitFilter] unit", UniqueTarget.Conditional),
    ConditionalAboveHP("when above [positiveAmount] HP", UniqueTarget.Conditional),
    ConditionalBelowHP("when below [positiveAmount] HP", UniqueTarget.Conditional),
    ConditionalBelowMovement("when below [positiveAmount] movement", UniqueTarget.Conditional),
    ConditionalAboveMovement("when above [nonNegativeAmount] movement", UniqueTarget.Conditional),
    ConditionalHasNotUsedOtherActions("if it hasn't used other actions yet", UniqueTarget.Conditional),
    ConditionalStackedWithUnit("when stacked with a [mapUnitFilter] unit", UniqueTarget.Conditional),
    ConditionalNotStackedWithUnit("when not stacked with a [mapUnitFilter] unit", UniqueTarget.Conditional),

    /////// tile conditionals
    ConditionalNeighborTiles("with [nonNegativeAmount] to [nonNegativeAmount] neighboring [tileFilter] tiles", UniqueTarget.Conditional),
    ConditionalInTiles("in [tileFilter] tiles", UniqueTarget.Conditional),
    ConditionalInTilesNot("in tiles without [tileFilter]", UniqueTarget.Conditional),
    ConditionalNearTiles("within [positiveAmount] tiles of a [tileFilter]", UniqueTarget.Conditional),

    ConditionalAdjacentTo("in tiles adjacent to [tileFilter] tiles", UniqueTarget.Conditional),

    ConditionalNotAdjacentTo("in tiles not adjacent to [tileFilter] tiles", UniqueTarget.Conditional),


    /////// area conditionals
    ConditionalOnWaterMaps("on water maps", UniqueTarget.Conditional),
    ConditionalInRegionOfType("in [regionType] Regions", UniqueTarget.Conditional),
    ConditionalInRegionExceptOfType("in all except [regionType] Regions", UniqueTarget.Conditional),

    /////// countables conditionals
    ConditionalCountableEqualTo("when number of [countable] is equal to [countable]", UniqueTarget.Conditional),
    ConditionalCountableDifferentThan("when number of [countable] is different than [countable]", UniqueTarget.Conditional),
    ConditionalCountableMoreThan("when number of [countable] is more than [countable]", UniqueTarget.Conditional),
    ConditionalCountableLessThan("when number of [countable] is less than [countable]", UniqueTarget.Conditional),
    ConditionalCountableBetween("when number of [countable] is between [countable] and [countable]", UniqueTarget.Conditional,
        docDescription = "'Between' is inclusive - so 'between 1 and 5' includes 1 and 5."),

    /////// carrying conditionals
    ConditionalWhenCarriedBy("when carried by [mapUnitFilter] units", UniqueTarget.Conditional),

    //endregion

    ///////////////////////////////////////// region 09 TRIGGERED ONE-TIME /////////////////////////////////////////


    OneTimeFreeUnit("Free [unit] appears", UniqueTarget.Triggerable),  // used in Policies, Buildings
    OneTimeAmountFreeUnits("[positiveAmount] free [unit] units appear", UniqueTarget.Triggerable), // used in Buildings
    OneTimeRebel("A [unit] rebels", UniqueTarget.Triggerable),  // used in Policies, Buildings
    OneTimeAmountRebels("[positiveAmount] [unit]s rebel", UniqueTarget.Triggerable), // used in Buildings
    OneTimeFreeUnitRuins("Free [unit] found in the ruins", UniqueTarget.Ruins), // Differs from "Free [] appears" in that it spawns near the ruins instead of in a city
    OneTimeFreePolicy("Free Social Policy", UniqueTarget.Triggerable), // used in Buildings
    OneTimeAmountFreePolicies("[positiveAmount] Free Social Policies", UniqueTarget.Triggerable),  // Not used in Vanilla
    OneTimeAmountFreeTenets("[positiveAmount] Free Tenets", UniqueTarget.Triggerable,
        docDescription = "Tenets are the policies of an ideology. A free tenet can be spent on those only, and does not make the next policy dearer"),
    OneTimeEnterGoldenAge("Empire enters golden age", UniqueTarget.Triggerable),  // used in Policies, Buildings
    OneTimeEnterGoldenAgeTurns("Empire enters a [positiveAmount]-turn Golden Age", UniqueTarget.Triggerable),
    OneTimeFreeGreatPerson("Free Great Person", UniqueTarget.Triggerable),  // used in Policies, Buildings
    OneTimeSpawnArchaeologySites("Archaeological sites appear around the world", UniqueTarget.Triggerable,
        docDescription = "Only once in a game: the first time this is triggered. 5 to 8 sites for each major civilization (see `archaeologySitesPerCivMin` and following in ModConstants) become resources of the ruleset's archaeological site resources, on tiles with a history of battle, ruins, razed cities or camps. " +
            "Put it on the technology that reveals them"),
    OneTimeExcavation("Excavate what was found here", UniqueTarget.Triggerable,
        docDescription = "For the improvement that an archaeologist builds on a site: when it is complete, its civilization chooses between an artifact or writing for a Great Work slot, culture, or a Landmark, and the archaeologist is used up"),
    OneTimeGainTourism("[positiveAmount] Tourism towards all civilizations we have met", UniqueTarget.Triggerable,
        docDescription = "Added to the influence of this civilization on each of them, not changed by modifiers. With the ModConstants `instantTourismLikeVp`, " +
            "times the speed's culture cost modifier and the tourism modifier towards each, cut to a whole number (the original's `AddTourismAllKnownCivsWithModifiers`)"),
    OneTimeGainTourismOfTriggeringAmount("Gain [relativeAmount]% of the triggering amount as Tourism towards all civilizations we have met", UniqueTarget.Triggerable,
        docDescription = "For triggers that carry an amount (see `Gain [relativeAmount]% of the triggering amount as [stat]`): the amount times the percentage, " +
            "cut off at the whole number, then handled as `[positiveAmount] Tourism towards all civilizations we have met` is. " +
            "Does nothing for a trigger without an amount (the original's `Trait_GAPToYield` tourism, CvPlayer::doInstantYield V:CvPlayer.cpp:27261-27282)"),
    OneTimeGainTourismTowardsEventCityOwner("[positiveAmount] Tourism towards the owner of the city of the event", UniqueTarget.Triggerable,
        docDescription = "Added to the influence on the major civilization that owns the city of the triggering event (the original's `ChangeInfluenceOn`, " +
            "V:CvCultureClasses.cpp:3699-3735): times the speed's culture cost modifier and the tourism modifier towards that civilization, cut to a whole number. " +
            "Nothing for a city-state or a civilization we have not met. Takes `(modified by game speed)`, as the instant yields do"),
    OneTimeConcertTour("Perform a concert tour: [positiveAmount] times our Tourism towards the civilization whose territory we are in, [positiveAmount]% of that towards each other civilization we have met", UniqueTarget.UnitTriggerable,
        docDescription = "The unit has to be in the territory of another living major civilization. The first amount is made at least 100, " +
            "and is multiplied twice by the game speed, as in the original. With the ModConstants `instantTourismLikeVp`, what each civilization gets also takes " +
            "the tourism modifier towards it"),
    CanExcavate("Can excavate archaeological sites", UniqueTarget.Unit,
        docDescription = "The unit can dig up sites if it can also build the improvement, and the AI sends it to them. Needed for what its finds are put to"),
    OneTimeCreateGreatWork("Create a Great Work", UniqueTarget.UnitTriggerable,
        docDescription = "The unit creates the Great Work that goes with its name (see `creator` in GreatWorks.json), in a free slot of a city of the civilization. " +
            "The unit must be in or next to one of the civilization's cities. Can only be used by units that have a name from a unit name group"),
    OneTimeGainGreatWork("Gain the [greatWork] Great Work", UniqueTarget.Triggerable,
        docDescription = "The work is placed in a free slot of the city that triggers it, or else of the nearest city that has one. Nothing happens if there is none"),
    OneTimeGainPopulation("[amount] population [cityFilter]", UniqueTarget.Triggerable),  // used in CN tower
    OneTimeGainPopulationRandomCity("[amount] population in a random city", UniqueTarget.Triggerable),
    OneTimeDiscoverTech("Discover [tech]", UniqueTarget.Triggerable),
    OneTimeAdoptPolicyOrBelief("Adopt [policy/belief]", UniqueTarget.Triggerable),
    OneTimeRemovePolicy("Remove [policyFilter]", UniqueTarget.Triggerable),
    OneTimeRemovePolicyRefund("Remove [policyFilter] and refund [amount]% of its cost", UniqueTarget.Triggerable),
    OneTimeFreeTech("Free Technology", UniqueTarget.Triggerable),  // used in Buildings
    OneTimeAmountFreeTechs("[positiveAmount] Free Technologies", UniqueTarget.Triggerable),  // used in Policy
    OneTimeFreeTechRuins("[positiveAmount] free random researchable Tech(s) from the [eraFilter]", UniqueTarget.Triggerable),
    OneTimeRevealEntireMap("Reveals the entire map", UniqueTarget.Triggerable),  // used in tech
    OneTimeFreeBelief("Gain a free [beliefType] belief", UniqueTarget.Triggerable),
    OneTimeTriggerVoting("Triggers voting for the Diplomatic Victory", UniqueTarget.Triggerable),  // used in Building

    OneTimeConsumeResources("Instantly consumes [positiveAmount] [stockpiledResource]", UniqueTarget.Triggerable),
    OneTimeProvideResources("Instantly provides [positiveAmount] [stockpiledResource]", UniqueTarget.Triggerable),
    OneTimeSetStockpile("Set [stockpile] to [countable]", UniqueTarget.Triggerable, flags = setOf(UniqueFlag.AcceptsSpeedModifier)),
    OneTimeGainResource("Instantly gain [amount] [stockpile]", UniqueTarget.Triggerable, flags = setOf(UniqueFlag.AcceptsSpeedModifier)),
    OneTimeGainBorderCulture("Gain [amount] border culture", UniqueTarget.Triggerable, flags = setOf(UniqueFlag.AcceptsSpeedModifier),
        docDescription = "Adds culture to the triggering city's border growth only, not the civilization's culture (V:CvPlayer.cpp:27319-27330)."),
    OneTimeGainStat("Gain [amount] [stat]", UniqueTarget.Triggerable, flags = setOf(UniqueFlag.AcceptsSpeedModifier),
        docDescription = "Gold, Science, Culture and Faith go to the civilization (Culture also fills the border culture of the city of the trigger, if there is one). " +
            "Food and Production go to a city: the one of the trigger, else the capital (Food is added to its stored food, which does not fall under 0; " +
            "Production to its current construction while that is unfinished, else to its overflow, and never lowers either under 0), and without a city the unique does nothing. " +
            "Happiness can not be gained this way. With `(modified by game speed)` the amount is multiplied by the speed's `statCostModifiers` entry, or, with the ModConstants " +
            "`instantYieldsUseInstantYieldPercent`, by the speed's `instantYieldModifier`, and cut off at the whole number (Vox Populi's `CvPlayer::doInstantYield`)"),
    OneTimeGainStatOfTriggeringAmount("Gain [relativeAmount]% of the triggering amount as [stat]", UniqueTarget.Triggerable, flags = setOf(UniqueFlag.AcceptsSpeedModifier),
        docDescription = "For triggers that carry an amount: the citizens a city gains (`upon population growth`), the price paid (`upon buying something with [stat]`), " +
            "the production cost of a completed unit (`upon completing a [baseUnitFilter] unit`), the strength of the defeated unit (`upon defeating a [mapUnitFilter] unit`), " +
            "the new luxuries (`upon gaining a luxury resource`). The amount is multiplied by the percentage and cut off at the whole number (Vox Populi's `amount x percent / 100`), " +
            "then handled as `Gain [amount] [stat]` is. Does nothing for a trigger without an amount"),
    OneTimeGainStatRange("Gain [amount]-[amount] [civWideStat]", UniqueTarget.Triggerable, flags = setOf(UniqueFlag.AcceptsSpeedModifier)),
    OneTimeGainGoldenAgePoints("Gain [positiveAmount] Golden Age points", UniqueTarget.Triggerable,
        docDescription = "Added to the progress towards the next Golden Age (not changed by the game speed, as in the original's league project rewards)"),
    OneTimeGainPermanentStats("Permanently gain [stats]", UniqueTarget.Triggerable,
        docDescription = "The civilization-wide stats (for example `+3 Happiness`) are added for the rest of the game, as a unique of the civilization that is never removed"),
    OneTimeGainScienceTurns("Gain [positiveAmount] turns of Science", UniqueTarget.Triggerable,
        docDescription = "The recorded Science from the previous turns goes to current research or overflow, without Great Scientist or research agreement boosts"),
    OneTimeGainCityStateInfluence("Gain [amount] Influence with all City-States we have met", UniqueTarget.Triggerable),
    OneTimeGainPantheon("Gain enough Faith for a Pantheon", UniqueTarget.Triggerable),
    OneTimeGainProphet("Gain enough Faith for [positiveAmount]% of a Great Prophet", UniqueTarget.Triggerable),
    OneTimeGainTechPercent("Research [relativeAmount]% of [tech]", UniqueTarget.Triggerable),

    OneTimeTakeOverTilesInRadius("Gain control over [tileFilter] tiles in a [nonNegativeAmount]-tile radius", UniqueTarget.Triggerable),
    OneTimeTakeOverTilesInCity("Gain control over [positiveAmount] tiles [cityFilter]", UniqueTarget.Triggerable),

    // todo: The "up to [All]" used in vanilla json is not nice to read. Split?
    // Or just reword it without the 'up to', so it reads "Reveal [amount/'all'] [tileFilter] tiles within [amount] tiles"
    OneTimeRevealSpecificMapTiles("Reveal up to [positiveAmount/'all'] [tileFilter] within a [positiveAmount] tile radius", UniqueTarget.Triggerable),
    OneTimeRevealCrudeMap("From a randomly chosen tile [positiveAmount] tiles away from the ruins, reveal tiles up to [positiveAmount] tiles away with [positiveAmount]% chance", UniqueTarget.Ruins),
    OneTimeGlobalAlert("Triggers the following global alert: [comment]", UniqueTarget.Triggerable,
        docDescription = "Supported on Policies and Technologies.\n" +
            "For other targets, the generated Notification may not read nicely, and will likely not support translation." +
            " Reason: Your [comment] gets a generated introduction, other triggers usually notify _you_, not _others_," +
            " and that difference is currently handled by mapping text.\n" +
            "Conditionals evaluate in the context of the civilization having the Unique, not the recipients of the alerts."),
    OneTimeGlobalSpiesWhenEnteringEra("Every major Civilization gains a spy once a civilization enters this era", UniqueTarget.Era),
    OneTimeSpiesLevelUp("Promotes all spies [positiveAmount] time(s)", UniqueTarget.Triggerable),  // used in Policies, Buildings
    OneTimeGainSpy("Gain an extra spy", UniqueTarget.Triggerable,
        docDescription = "One spy; with the ModConstants `spyPointsLikeVp` it is one threshold of spy points (a spy, and the points kept below the threshold stay)"),  // used in Wonders
    OneTimeGainSpyPoints("Gain [amount] Spy Points", UniqueTarget.Triggerable,
        docDescription = "Only with the ModConstants `spyPointsLikeVp`. A spy is made for each time the points reach the threshold (100 in Vox Populi); a negative amount is a debt that the next points pay " +
            "first. The original's `Buildings.ExtraSpies`, `Policies.FreeSpy` and `Units.ExtraSpies` (CvPlayer::CreateSpies)"),

    SkipPromotion("Doing so will consume this opportunity to choose a Promotion", UniqueTarget.Promotion),
    FreePromotion("This Promotion is free", UniqueTarget.Promotion),

    OneTimeChangeTerrain("Turn this tile into a [terrainName] tile", UniqueTarget.Triggerable),
    OneTimeAddResource("Add [resource] to this tile", UniqueTarget.Triggerable),
    OneTimeRemoveResourcesFromTile("Remove [resourceFilter] resources from this tile", UniqueTarget.Triggerable),
    OneTimeRemoveImprovementsFromTile("Remove [improvementFilter] improvements from this tile", UniqueTarget.Triggerable),

    VpCombatClassesGainPromotion("Units of VP combat classes [comment] gain the [promotion] promotion", UniqueTarget.Global,
        docDescription = "With traitCombatClassPromotionsLikeVp, grants this free promotion on creation to units whose verified VP combat class is in the comma-separated list. " +
            "On a building it also gives the promotion to the units of those classes that exist when the building is constructed (VP's free promotion of a wonder).",
        flags = UniqueFlag.setOfHiddenToUsers),
    UnitsGainPromotion("[mapUnitFilter] units gain the [promotion] promotion", UniqueTarget.Triggerable,
        docDescription = "Works only with promotions that are valid for the unit's type - or for promotions that do not specify any."),  // Not used in Vanilla
    FreeStatBuildings("Provides the cheapest [stat] building in your first [positiveAmount] cities for free", UniqueTarget.Triggerable),  // used in Policy
    FreeSpecificBuildings("Provides a [buildingName] in your first [positiveAmount] cities for free", UniqueTarget.Triggerable),  // used in Policy
    TriggerEvent("Triggers a [event] event", UniqueTarget.Triggerable),
    MarkTutorialComplete("Mark tutorial [comment] complete", UniqueTarget.Triggerable, flags = UniqueFlag.setOfHiddenNoConditionals),
    PlaySound("Play [comment] sound", UniqueTarget.Triggerable, flags = UniqueFlag.setOfHiddenToUsers,
        docDescription = "See [Images and Audio](Images-and-Audio.md#sounds) for a list of available sounds."),
    GetLeaderTitle("Get the leader title of [leaderTitle]", UniqueTarget.Triggerable, flags = UniqueFlag.setOfHiddenToUsers),
    ChooseMusic("Choose a music track for [param], [param], [param]", UniqueTarget.Triggerable, flags = UniqueFlag.setOfHiddenToUsers,
        docDescription = CHOOSE_MUSIC_DOCSTRING),

    //endregion

    ///////////////////////////////////////// region 09 UNIT TRIGGERABLES /////////////////////////////////////////

    OneTimeUnitHeal("[unitTriggerTarget] heals [positiveAmount] HP", UniqueTarget.UnitTriggerable),
    OneTimeUnitDamage("[unitTriggerTarget] takes [positiveAmount] damage", UniqueTarget.UnitTriggerable),
    OneTimeUnitGainXP("[unitTriggerTarget] gains [amount] XP", UniqueTarget.UnitTriggerable),
    OneTimeUnitUpgrade("[unitTriggerTarget] upgrades for free", UniqueTarget.UnitTriggerable),
    OneTimeUnitSpecialUpgrade("[unitTriggerTarget] upgrades for free including special upgrades", UniqueTarget.UnitTriggerable),
    OneTimeUnitGainPromotion("[unitTriggerTarget] gains the [promotion] promotion", UniqueTarget.UnitTriggerable),
    OneTimeUnitRemovePromotion("[unitTriggerTarget] loses the [promotion] promotion", UniqueTarget.UnitTriggerable),
    OneTimeUnitGainMovement("[unitTriggerTarget] gains [positiveAmount] movement", UniqueTarget.UnitTriggerable),
    OneTimeUnitLoseMovement("[unitTriggerTarget] loses [positiveAmount] movement", UniqueTarget.UnitTriggerable),
    OneTimeUnitGainStatus("[unitTriggerTarget] gains the [promotion] status for [positiveAmount] turn(s)", UniqueTarget.UnitTriggerable,
        docDescription = "Statuses are temporary promotions. They do not stack, and reapplying a specific status take the highest number - so reapplying a 3-turn on a 1-turn makes it 3, but doing the opposite will have no effect. " +
                "Turns left on the status decrease at the *start of turn*, so bonuses applied for 1 turn are stll applied during other civ's turns."),
    OneTimeUnitLoseStatus("[unitTriggerTarget] loses the [promotion] status", UniqueTarget.UnitTriggerable),
    OneTimeUnitDestroyed("[unitTriggerTarget] is destroyed", UniqueTarget.UnitTriggerable),
    OneTimeUnitTakeOverCityState("[unitTriggerTarget] takes over the City-State owning the tile it's standing on", UniqueTarget.UnitTriggerable,
        docDescription = "Only allows taking over City-States not at war with the unit's root nation. Does not require a friendship or an alliance with the target City-State."),
    OneTimeUnitGetsName("[unitTriggerTarget] gets a name from the [unitNameGroup] group", UniqueTarget.UnitTriggerable),
    //endregion


    ///////////////////////////////////////// region 10 TRIGGERS /////////////////////////////////////////

    TriggerUponResearch("upon discovering [techFilter] technology", UniqueTarget.TriggerCondition),
    TriggerUponEnteringEra("upon entering the [era]", UniqueTarget.TriggerCondition),
    TriggerUponEnteringEraUnfiltered("upon entering a new era", UniqueTarget.TriggerCondition),
    TriggerUponAdoptingPolicyOrBelief("upon adopting [policy/belief]", UniqueTarget.TriggerCondition),
    /** Any policy or branch the civilization adopts, not the policy that completes a branch: Vox Populi's INSTANT_YIELD_TYPE_POLICY_UNLOCK, which CvPlayer::doAdoptPolicy
     *  and CvPlayerPolicies::DoUnlockPolicyBranch fire (V:CvPlayer.cpp:24323-24395, V:CvPolicyClasses.cpp:5120-5188) and the branch's finisher does not */
    TriggerUponAdoptingAnyPolicy("upon adopting a policy", UniqueTarget.TriggerCondition,
        docDescription = "Any policy or the opening of a branch, but not the policy given for completing a branch"),
    TriggerUponSpreadingReligion("upon spreading a religion to a city", UniqueTarget.TriggerCondition,
        docDescription = "A unit's Spread Religion action in any city, after the pressure. The Triggering amount is one more than the followers its religion won there"),
    TriggerUponSpreadingReligionAbroad("upon spreading a religion to a city of another civilization", UniqueTarget.TriggerCondition,
        docDescription = "A unit's Spread Religion action in a city of another civilization, before the pressure. " +
            "The Triggering amount is one more than the city's followers of other religions"),
    TriggerUponCityAdoptingOurReligion("upon a city adopting our religion for the first time", UniqueTarget.TriggerCondition,
        docDescription = "A city of any civilization whose majority becomes a religion, not a pantheon, that it never had before. " +
            "For the owner of the religion's holy city, in the holy city, if the religion is its state religion"),
    TriggerUponDeclaringWarFiltered("upon declaring war on [civFilter] Civilizations", UniqueTarget.TriggerCondition),
    TriggerUponBeingDeclaredWarUpon("upon being declared war on by [civFilter] Civilizations", UniqueTarget.TriggerCondition),
    TriggerUponEnteringWar("upon entering a war with [civFilter] Civilizations", UniqueTarget.TriggerCondition),
    TriggerUponSigningPeace("upon signing a peace treaty with [civFilter] Civilizations", UniqueTarget.TriggerCondition),
    TriggerUponWinningWar("upon winning a war", UniqueTarget.TriggerCondition,
        docDescription = "With the ModConstants `warVictoryLikeVp` (the original's DoWarVictoryBonuses): a peace deal with a war score of at least 25 that the other side " +
            "surrenders, a peace with a third civilization (not a City-State) brokered with such a score, every major civilization at war with a major one that is " +
            "eliminated, the major civilization that eliminates a City-State"),
    TriggerUponDeclaringFriendship("upon declaring friendship", UniqueTarget.TriggerCondition),
    TriggerUponSigningDefensivePact("upon declaring a defensive pact", UniqueTarget.TriggerCondition),
    TriggerUponEnteringGoldenAge("upon entering a Golden Age", UniqueTarget.TriggerCondition),
    TriggerUpponEndingGoldenAge("upon ending a Golden Age", UniqueTarget.TriggerCondition),
    /** Can be placed upon both units and as global */
    TriggerUponConqueringCity("upon conquering a city", UniqueTarget.TriggerCondition, UniqueTarget.UnitTriggerCondition),
    TriggerUponAcquiringCity("upon acquiring a city", UniqueTarget.TriggerCondition,
        docDescription = "Triggers once for each city that changes hands to this civilization in any way: conquest, liberation, marriage with a City-State, or a trade. " +
            "Not for founded cities. The relevant city is the acquired one, so `in this city` filters work (CvPlayer::acquireCity)"),
    TriggerUponLosingCity("upon losing a city", UniqueTarget.TriggerCondition),
    TriggerUponFoundingCity("upon founding a city", UniqueTarget.TriggerCondition),
    TriggerUponBuildingImprovement("upon building a [improvementFilter] improvement", UniqueTarget.TriggerCondition, UniqueTarget.UnitTriggerCondition),
    TriggerUponDiscoveringNaturalWonder("upon discovering a Natural Wonder", UniqueTarget.TriggerCondition),
    TriggerUponConstructingBuilding("upon constructing [buildingFilter]", UniqueTarget.TriggerCondition),
    // We have a separate trigger to include the cityFilter, since '[in all cities]' can be read '*only* if it's in all cities'
    TriggerUponConstructingBuildingCityFilter("upon constructing [buildingFilter] [cityFilter]", UniqueTarget.TriggerCondition),
    TriggerUponGainingUnit("upon gaining a [baseUnitFilter] unit", UniqueTarget.TriggerCondition),
    TriggerUponLosingUnit("upon losing a [mapUnitFilter] unit", UniqueTarget.TriggerCondition),
    TriggerUponTurnEnd("upon turn end", UniqueTarget.TriggerCondition, UniqueTarget.UnitTriggerCondition),
    TriggerUponTurnStart("upon turn start", UniqueTarget.TriggerCondition, UniqueTarget.UnitTriggerCondition),

    TriggerUponFoundingPantheon("upon founding a Pantheon", UniqueTarget.TriggerCondition),
    TriggerUponFoundingReligion("upon founding a Religion", UniqueTarget.TriggerCondition),
    TriggerUponEnhancingReligion("upon enhancing a Religion", UniqueTarget.TriggerCondition),
    TriggerUponProjectTier("upon reaching contribution tier [positiveAmount] of a World Congress project", UniqueTarget.TriggerCondition,
        docDescription = "Only used on the resolutions that are projects (`projectCostPerPlayer` in Resolutions.json): the effect is triggered for every civilization that completes the project with this contribution tier or a higher one"),

    // The events of Vox Populi's CvPlayer::doInstantYield, see InstantYields: a building's unique with `in this city` fires only for the event of its own city,
    // any other unique of a building, of a policy, a belief, a nation, a tech or an era fires once and is credited to the city of the event, else to the capital.
    // Minor civilizations and barbarians receive none of these
    TriggerUponPopulationGrowth("upon population growth", UniqueTarget.TriggerCondition,
        docDescription = "When a city's population grows above the highest it ever had (a city that starves and regrows gets nothing, nor does a city in resistance or on the turn it was founded), " +
            "whether by food, by a unique or by a building. The triggering amount is the citizens gained (`Gain [relativeAmount]% of the triggering amount as [stat]`, `<for every [Triggering amount]>`) " +
            "(`CvCity::setPopulation`, `INSTANT_YIELD_TYPE_BIRTH`)"),
    TriggerUponAcquiringTile("upon acquiring a [tileFilter] tile through [tileAcquisition]", UniqueTarget.TriggerCondition,
        docDescription = "Once for each tile that a city of this civilization takes in that way (`INSTANT_YIELD_TYPE_BORDERS`, `..._CULTURE_BOMB`, the `Trait_YieldFromTile...` tables). " +
            "The filter is checked on the tile, so `[Hill]` or `[Desert]` pick the terrain. When the culture of a city is enough for a new tile but it has none left to take, it still gets " +
            "the yield once for each tile it would have taken, for `border growth` and the tile filter `[All]` only"),
    TriggerUponBuying("upon buying something with [stat]", UniqueTarget.TriggerCondition,
        docDescription = "When a city buys a building or a unit with that stat, after the price is paid. The triggering amount is the price (`Gain [relativeAmount]% of the triggering amount as [stat]`). " +
            "With `in this city` the unique of a building fires for the buying city only (`INSTANT_YIELD_TYPE_PURCHASE`, `..._FAITH_PURCHASE`)"),
    TriggerUponCompletingUnit("upon completing a [baseUnitFilter] unit", UniqueTarget.TriggerCondition,
        docDescription = "When a city completes the unit with its production, not when it buys it. The triggering amount is the unit's production cost (`INSTANT_YIELD_TYPE_U_PROD`)"),
    TriggerUponPillaging("upon pillaging a tile", UniqueTarget.TriggerCondition,
        docDescription = "When a unit pillages an improvement in the territory of another civilization. The city of the event is the city that made the unit, else the capital " +
            "(`CvUnit::pillage`, `INSTANT_YIELD_TYPE_PILLAGE`, `..._PILLAGE_GLOBAL`)"),
    TriggerUponWltkdStart("upon We Love The King Day starting", UniqueTarget.TriggerCondition,
        docDescription = "In the city that starts celebrating (`CvCity::ChangeWeLoveTheKingDayCounter`, `INSTANT_YIELD_TYPE_WLTKD_START`)"),
    TriggerUponBaktunEnd("upon the end of a b'ak'tun", UniqueTarget.TriggerCondition,
        docDescription = "When a civilization with the Long Count sees a new b'ak'tun begin, in each of its cities (`INSTANT_YIELD_TYPE_BAKTUN_END`); " +
            "only with the ModConstants `longCountYieldsLikeVp`"),
    TriggerUponCompletingTradeRoute("upon completing a [tradeRouteKind] trade route", UniqueTarget.TriggerCondition,
        docDescription = "When a trade route of the civilization ends, in the city it started in (and in the destination city for a domestic route): `international`, `domestic` or `any` " +
            "(`INSTANT_YIELD_TYPE_TR_END`, V:CvTradeClasses.cpp:2606-2650: once for each end of a domestic route, so twice for a unique that does not name a city). Not fired for a route " +
            "that was plundered or cancelled"),
    TriggerUponTradeUnitMoving("upon a trade route unit moving", UniqueTarget.TriggerCondition,
        docDescription = "Once each turn that a trade unit of the civilization moves along its route, and when it starts, in the city the route starts in, however many steps it makes " +
            "(`INSTANT_YIELD_TYPE_TR_MOVEMENT`, V:CvTradeClasses.cpp:2069-2146, V:CvPlayer.cpp:26826-26838)"),
    TriggerUponPlunderingTradeRoute("upon plundering a trade route", UniqueTarget.TriggerCondition, UniqueTarget.UnitTriggerCondition,
        docDescription = "When a unit of the civilization plunders a trade route, in the city the unit was made in (else the capital); as a unit's own unique it is the unit " +
            "that gains (`INSTANT_YIELD_TYPE_PLUNDER_TRADE_ROUTE`, V:CvTradeClasses.cpp:5034, V:CvPlayer.cpp:26863-26870)"),
    TriggerUponDemandingTribute("upon demanding tribute from a City-State", UniqueTarget.TriggerCondition,
        docDescription = "When the civilization takes gold from a City-State with the ModConstants `cityStateBullyLikeVp`, in the capital. The triggering amount is the gold taken " +
            "(`Gain [relativeAmount]% of the triggering amount as [stat]`: the original's `Policy_YieldFromMinorDemand` and `Trait_YieldFromMinorDemand`, INSTANT_YIELD_TYPE_BULLY)"),
    TriggerUponWorldCongressSession("upon a World Congress session starting", UniqueTarget.TriggerCondition,
        docDescription = "Only with the ModConstants `leagueSessionRulesLikeVp`. When a REGULAR session starts (not a special one), for every living major civilization with delegates, in the capital. " +
            "The triggering amount is the civilization's delegates in the session (`CvLeague::StartSession`, V:CvVotingClasses.cpp:7292-7303, `INSTANT_YIELD_TYPE_DELEGATES`: " +
            "the original's `Policy_YieldFromDelegateCount`, Statecraft's finisher)"),
    TriggerUponPassingProposal("upon a proposal of ours passing", UniqueTarget.TriggerCondition,
        docDescription = "Only with the ModConstants `leagueSessionRulesLikeVp`. When a proposal of a civilization passes in the World Congress, an enactment or a repeal, for the civilization that proposed it " +
            "(not for the proposals of the World Congress itself), in every city, before the resolution takes effect (`CvLeague::FinishSession`, V:CvVotingClasses.cpp:7624 and 8028, " +
            "`INSTANT_YIELD_TYPE_PROPOSAL`: the original's `Belief_YieldFromProposal`, Global Commandments)"),
    TriggerUponGainingLuxury("upon gaining a luxury resource", UniqueTarget.TriggerCondition,
        docDescription = "When the civilization has more of a luxury resource than it ever had (without what it imports), in the capital. The triggering amount is " +
            "how many it has more (`CvPlayer::CheckForLuxuryResourceGainInstantYields`, `INSTANT_YIELD_TYPE_LUXURY_RESOURCE_GAIN`)"),
    TriggerUponSpyMission("upon performing a spy mission", UniqueTarget.TriggerCondition,
        docDescription = "Only with the ModConstants `espionageLikeVp`. When a spy of the civilization finishes a mission, killed or not, in every city of the civilization " +
            "(CvPlayerEspionage::ProcessSpyMissionResult, V:CvEspionageClasses.cpp:1637, `INSTANT_YIELD_TYPE_SPY_ATTACK`: each city pays its own `Building_YieldFromSpyAttack`)"),
    TriggerUponSpyOutcome("upon [spyOutcome] a foreign spy in one of our cities", UniqueTarget.TriggerCondition,
        docDescription = "Only with the ModConstants `espionageLikeVp`. When a spy of another civilization did a mission in a city of this civilization and was found out, in that city only " +
            "(V:CvEspionageClasses.cpp:1586-1627 and 1663-1669; `INSTANT_YIELD_TYPE_SPY_DEFENSE`, `..._IDENTIFY`, `..._DEFENSE_OR_ID`). `killing` when the spy was killed; `identifying without killing` " +
            "when it was identified and lived (a spy that was killed and identified is only killed: the original's `else if`); `killing or identifying` for either; `identifying` when it was identified, " +
            "killed or not (the counterspy focus's yields and Double Agents)"),
    TriggerUponRiggingElection("upon winning a City-State election with our spy", UniqueTarget.TriggerCondition,
        docDescription = "Only with the ModConstants `espionageLikeVp`. When the civilization wins a rigged City-State election, in every city of the civilization " +
            "(CvMinorCivAI::DoElection, V:CvMinorCivAI.cpp:15296-15300, `INSTANT_YIELD_TYPE_SPY_RIG_ELECTION`: each city pays its own `Building_YieldFromSpyRigElection`)"),

    //endregion


    ///////////////////////////////////////// region 11 UNIT TRIGGERS /////////////////////////////////////////

    TriggerUponCombat("upon entering combat", UniqueTarget.UnitTriggerCondition),
    TriggerUponDamagingUnit("upon damaging a [mapUnitFilter] unit", UniqueTarget.UnitTriggerCondition,
        docDescription = "Can apply triggers to to damaged unit by setting the first parameter to 'Target Unit'"),
    TriggerUponDefeatingUnit("upon defeating a [mapUnitFilter] unit", UniqueTarget.UnitTriggerCondition, UniqueTarget.TriggerCondition,
        docDescription = NUCLEAR_EXCLUSION_EXPLANATION + " Also usable on the uniques of nations, buildings, policies and beliefs: they fire when a unit or a city of the civilization " +
            "defeats the unit, in the city the unit was made in (else the capital), and the triggering amount is the strength of the defeated unit (the higher of melee and ranged), " +
            "as Vox Populi's `CvPlayer::DoYieldsFromKill` takes the yields from kills"),
    TriggerUponExpendingUnit("upon expending a [mapUnitFilter] unit", UniqueTarget.TriggerCondition),
    TriggerUponDefeat("upon being defeated", UniqueTarget.UnitTriggerCondition,
        docDescription = NUCLEAR_EXCLUSION_EXPLANATION),
    TriggerUponPromotion("upon being promoted", UniqueTarget.UnitTriggerCondition),
    TriggerUponPromotionGain("upon gaining the [promotion] promotion", UniqueTarget.UnitTriggerCondition),
    TriggerUponPromotionLoss("upon losing the [promotion] promotion", UniqueTarget.UnitTriggerCondition),
    TriggerUponStatusGain("upon gaining the [promotion] status", UniqueTarget.UnitTriggerCondition),
    TriggerUponStatusLoss("upon losing the [promotion] status", UniqueTarget.UnitTriggerCondition),
    TriggerUponLosingHealth("upon losing at least [positiveAmount] HP in a single attack", UniqueTarget.UnitTriggerCondition),
    TriggerUponEndingTurnInTile("upon ending a turn in a [tileFilter] tile", UniqueTarget.UnitTriggerCondition),
    TriggerUponDiscoveringTile("upon discovering a [tileFilter] tile", UniqueTarget.UnitTriggerCondition),
    TriggerUponEnteringTile("upon entering a [tileFilter] tile", UniqueTarget.UnitTriggerCondition),
    TriggerUponDiplomaticMission("upon conducting a diplomatic mission", UniqueTarget.UnitTriggerCondition,
        docDescription = "After the influence of the mission is given, before the unit is used up, as Vox Populi's `CvUnit::trade` creates the unit's spies (`Units.ExtraSpies`: " +
            "`Gain [n] Spy Points <upon conducting a diplomatic mission>`). Only with the ModConstants `diplomaticMissionsLikeVp`, which offers the mission"),

    //endregion

    ///////////////////////////////////////////// region 90 META /////////////////////////////////////////////

    ConditionalTimedUnique("for [nonNegativeAmount] turns", UniqueTarget.MetaModifier,
        docDescription = "Turns this unique into a trigger, activating this unique as a *global* unique for a number of turns"),

    AiChoiceWeight("[relativeAmount]% weight to this choice for AI decisions",
        UniqueTarget.Building,
        UniqueTarget.EventChoice,
        UniqueTarget.FollowerBelief,
        UniqueTarget.FounderBelief,
        UniqueTarget.Promotion,
        flags = UniqueFlag.setOfHiddenToUsers),

    UnitActionPriority("with [amount] priority",
        UniqueTarget.UnitActionModifier,
        UniqueTarget.MetaModifier, // Can also be applied to UniqueTarget.Triggerable
        flags = UniqueFlag.setOfHiddenToUsers,
        docDescription = "How often this action is used, a higher value means more often and that it should be on an earlier page. " +
        "100 is very frequent, 50 is somewhat frequent, less than 25 is press one time for multi-turn movement. " +
        "A Rare case is > 100 if a button is something like add in capital, promote or something, " +
        "we need to inform the player that taking the action is an option."),

    HiddenFromCivilopedia("Will not be displayed in Civilopedia", *UniqueTarget.Displayable, flags = UniqueFlag.setOfHiddenToUsers,
        docDescription = "Supports conditionals that need only a Game as context and nothing else.\n" +
            "Most conditionals require at least a Civilization and will **not** work.\n" +
            "Note that when Civilopedia runs from main menu, conditionals will be ignored."),
    ShowsWhenUnbuilable("Shown while unbuilable", UniqueTarget.Building, UniqueTarget.Unit, flags = UniqueFlag.setOfHiddenToUsers),
    ModifierHiddenFromUsers("hidden from users", UniqueTarget.MetaModifier),
    WillNotBeChosenForNewGames("Will not be chosen for new games", UniqueTarget.Nation, UniqueTarget.Victory,
        docDescription = "Unconditional - it is evaluated while a game is being set up, where there is nothing to evaluate conditionals against."),

    ForEveryCountable("for every [countable]", UniqueTarget.MetaModifier,
        docDescription = "Works for positive numbers only"),
    ForEveryAdjacentTile("for every adjacent [tileFilter]", UniqueTarget.MetaModifier,
        docDescription = "Works for positive numbers only"),
    ForEveryAmountCountable("for every [positiveAmount] [countable]", UniqueTarget.MetaModifier,
        docDescription = "Works for positive numbers only"),
    ForEachUnitWithinTiles("for each [mapUnitFilter] unit within [positiveAmount] tiles", UniqueTarget.MetaModifier,
        docDescription = "Triggers this unique once for each of your units that matches the filter, instead of once for the triggering unit. " +
            "Distance 0 is the tile of the triggering unit, 1 adds its neighbors. " +
            "Only applies to unit-triggerable uniques triggered by a unit, and only to units of the same civilization. " +
            "`[This Unit]` then refers to each matching unit in turn - add `other` to the filter to leave out the triggering unit. " +
            "Not performable (and so a unit action is disabled) if no unit would be affected."),

    ModifiedByGameSpeed("(modified by game speed)", UniqueTarget.MetaModifier,
        docDescription = "Can only be applied to certain uniques, see details of each unique for specifics"),
    ModifiedByGameProgress("(modified by game progress up to [relativeAmount]%)", UniqueTarget.MetaModifier,
        docDescription = "Can only be applied to certain uniques, see details of each unique for specifics"),
    Comment("Comment [comment]", *UniqueTarget.Displayable,
        docDescription = "Allows displaying arbitrary text in a Unique listing. Only the text within the '[]' brackets will be displayed, the rest serves to allow Ruleset validation to recognize the intent."),
    CivilopediaLink("Civilopedia link [pediaLink]", UniqueTarget.MetaModifier, flags = UniqueFlag.setOfHiddenToUsers,
        docDescription = "Allows linking a unique to any Civilopedia page when it is listed in Civilopedia normally. This overrides automatic links to objects in the unique's parameters."),

    // Formerly `ModOptionsConstants`
    DiplomaticRelationshipsCannotChange("Diplomatic relationships cannot change", UniqueTarget.ModOptions, flags = UniqueFlag.setOfNoConditionals),
    ConvertGoldToScience("Can convert gold to science with sliders", UniqueTarget.ModOptions, flags = UniqueFlag.setOfNoConditionals),
    AllowCityStatesSpawnUnits("Allow City States to spawn with additional units", UniqueTarget.ModOptions, flags = UniqueFlag.setOfNoConditionals),
    TradeCivIntroductions("Can trade civilization introductions for [positiveAmount] Gold", UniqueTarget.ModOptions, flags = UniqueFlag.setOfNoConditionals),
    DisableReligion("Disable religion", UniqueTarget.ModOptions, flags = UniqueFlag.setOfNoConditionals),
    CanOnlyStartFromStartingEra("Can only start games from the starting era", UniqueTarget.ModOptions, flags = UniqueFlag.setOfNoConditionals,
        docDescription = "In this case, 'starting era' means the first defined Era in the entire ruleset."),
    AllowRazeCapital("Allow raze capital", UniqueTarget.ModOptions, flags = UniqueFlag.setOfNoConditionals),
    AllowRazeHolyCity("Allow raze holy city", UniqueTarget.ModOptions, flags = UniqueFlag.setOfNoConditionals),
    CityStatesSearchForFirstCitySite(
        "City-states search for first city location",
        UniqueTarget.ModOptions,
        flags = UniqueFlag.setOfNoConditionals,
        docDescription = "By default, city-state settlers with no cities yet found on their current tile when valid " +
            "(predetermined map-gen / editor start). With this unique they use the same nearby-site search as major civs.",
    ),

    SuppressWarnings("Suppress warning [validationWarning]", *UniqueTarget.CanIncludeSuppression, flags = UniqueFlag.setOfHiddenNoConditionals, docDescription = Suppression.uniqueDocDescription),

    // Declarative Mod compatibility (see [ModCompatibility]):
    // Note there is currently no display for these, but UniqueFlag.HiddenToUsers is not set.
    // That means we auto-template and ask our translators for a translation that is currently unused.
    //todo To think over - leave as is for future use or remove templates and translations by adding the flag?

    ModIncompatibleWith("Mod is incompatible with [modFilter]", UniqueTarget.ModOptions, flags = UniqueFlag.setOfNoConditionals,
        docDescription = "Specifies that your Mod is incompatible with another. Always treated symmetrically, and cannot be overridden by the Mod you are declaring as incompatible."),
    ModRequires("Mod requires [modFilter]", UniqueTarget.ModOptions, flags = UniqueFlag.setOfNoConditionals,
        docDescription = "Specifies that your Extension Mod is only available if any other Mod matching the filter is active.\n" +
        "Multiple copies of this Unique cannot be used to specify alternatives, they work as 'and' logic. If you need alternates and wildcards can't filter them well enough, please open an issue."),
    ModIsAudioVisualOnly("Should only be used as permanent audiovisual mod", UniqueTarget.ModOptions, flags = UniqueFlag.setOfNoConditionals),
    ModIsAudioVisual("Can be used as permanent audiovisual mod", UniqueTarget.ModOptions, flags = UniqueFlag.setOfNoConditionals),
    ModIsNotAudioVisual("Cannot be used as permanent audiovisual mod", UniqueTarget.ModOptions, flags = UniqueFlag.setOfNoConditionals),
    ModMapPreselection("Mod preselects map [comment]", UniqueTarget.ModOptions, flags = UniqueFlag.setOfNoConditionals,
        docDescription = "Only meaningful for Mods containing several maps. When this mod is selected on the new game screen's custom maps mod dropdown, the named map will be selected on the map dropdown. Also disables selection by recently modified. Case insensitive."),
    ConditionalModEnabled("if [modFilter] is enabled", UniqueTarget.Conditional),
    ConditionalModNotEnabled("if [modFilter] is not enabled", UniqueTarget.Conditional),

    // endregion

    ///////////////////////////////////////////// region 99 DEPRECATED /////////////////////////////////////////////
    
    // Deprecated uniques should be moved as-is to the DeprecatedUniques.kt file

    // Keep the endregion after the semicolon or it won't work
    ;
    // endregion

    /** A map of allowed [UniqueParameterType]s per parameter position. Initialized from overridable function [parameterTypeMapInitializer]. */
    val parameterTypeMap = parameterTypeMapInitializer()

    /** For uniques that have "special" parameters that can accept multiple types, we can override them manually
     *  For 95% of cases, auto-matching is fine. */
    @Readonly
    internal open fun parameterTypeMapInitializer(): ArrayList<List<UniqueParameterType>> {
        val map = ArrayList<List<UniqueParameterType>>()
        for (placeholder in text.getPlaceholderParameters()) {
            val matchingParameterTypes = placeholder
                .split('/')
                .mapNotNull { UniqueParameterType.safeValueOf(it.replace(numberRegex, "")) }
            map.add(matchingParameterTypes)
        }
        return map
    }

    val targetTypes = HashSet<UniqueTarget>(targets.size)

    init {
        targetTypes.addAll(targets)
    }

    val placeholderText = text.getPlaceholderText()

    /** Ordinal determines severity - ordered from least to most severe, so we can use Severity >=  */
    enum class UniqueParameterErrorSeverity {

        /** This is a warning, regardless of what ruleset we're in.
         * This is for filters that can also potentially accept free text, like UnitFilter and TileFilter */
        PossibleFilteringUnique {
            override fun getRulesetErrorSeverity() = RulesetErrorSeverity.WarningOptionsOnly
        },

        /** An error, but only because of other information in the current ruleset.
         * This means that if this is an *add-on* to a different mod, it could be correct.
         * This is a problem like "unit/resource/tech name doesn't exist in ruleset" - definite bug */
        RulesetSpecific {
            // Report Warning on the first pass of RulesetValidator only, where mods are checked standalone
            // but upgrade to error when the econd pass asks, which runs only for combined or base rulesets.
            override fun getRulesetErrorSeverity() = RulesetErrorSeverity.Warning
        },

        /** An error, regardless of the ruleset we're in.
         * This is a problem like "numbers don't parse", "stat isn't stat", "city filter not applicable" */
        RulesetInvariant {
            override fun getRulesetErrorSeverity() = RulesetErrorSeverity.Error
        },
        ;

        /** Done as function instead of property so we can in the future upgrade severities depending
         *  on the [RulesetValidator] "pass": [severityToReport]==[RulesetInvariant] means it's the
         *  first pass that also runs for extension mods without a base mixed in; the complex check
         *  runs with [severityToReport]==[RulesetSpecific].
         */
        @Readonly abstract fun getRulesetErrorSeverity(): RulesetErrorSeverity
    }

    @Readonly
    fun getDeprecationAnnotation(): Deprecated? = declaringJavaClass.getField(name)
        .getAnnotation(Deprecated::class.java)

    /** Checks whether a specific [uniqueTarget] as e.g. given by [IHasUniques.getUniqueTarget] works with `this` UniqueType */
    @Readonly
    fun canAcceptUniqueTarget(uniqueTarget: UniqueTarget) =
        targetTypes.any { uniqueTarget.canAcceptUniqueTarget(it) }

    override fun toString() = text

    companion object {
        val uniqueTypeMap: Map<String, UniqueType> = entries.associateBy { it.placeholderText }
    }
}
