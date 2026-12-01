ApItems = {}

function ApItems.dispatch(msg)
    local num = tonumber(string.match(msg, "%d+$"))
    if not num then return end

    local player = getSpecificPlayer(0)
    if not player then return end

    local dispatch = {
        ["^AP_RAND_FOOD_"]               = ApItems.giveRandomFood,
        ["^AP_RAND_CLOTH_"]              = ApItems.giveRandomCloth,
        ["^AP_RAND_WEAPON_"]             = ApItems.giveRandomWeapons,
        ["^AP_RAND_LITERATURE_"]         = ApItems.giveRandomLiterature,
        ["^AP_RAND_CONTAINER_"]          = ApItems.giveRandomContainer,
        ["^AP_RAND_DRAINABLE_"]          = ApItems.giveRandomDrainable,
        ["^AP_RAND_KEY_"]                = ApItems.giveRandomKey,
        ["^AP_RAND_NORMAL_"]             = ApItems.giveRandomNormal,
        ["^AP_RAND_RADIO_"]              = ApItems.giveRandomRadio,
        ["^AP_RAND_ALARMCLOCK_"]         = ApItems.giveRandomAlarmClock,
        ["^AP_RAND_MOVEABLE_"]           = ApItems.giveRandomMoveable,
        ["^AP_RAND_WEAPONPART_"]         = ApItems.giveRandomWeaponPart,
        ["^AP_RAND_MAP_"]                = ApItems.giveRandomMap,
        ["^AP_RAND_ALARMCLOCKCLOTHING_"] = ApItems.giveRandomAlarmClockClothing,
        ["^AP_RAND_MEDIC_"]              = ApItems.giveRandomMedic,
        ["^AP_RAND_AMMO_"]               = ApItems.giveRandomAmmo,
        ["^AP_RAND_TOOL_"]               = ApItems.giveRandomTool,
        ["^AP_RAND_EXPLOSIVES_"]         = ApItems.giveRandomExplosives,
        ["^AP_RAND_MATERIAL_"]           = ApItems.giveRandomMaterial,
        ["^AP_RAND_CARPART_"]            = ApItems.giveRandomCarPart,
        ["^AP_RAND_GARDENING_"]          = ApItems.giveRandomGardening,
        ["^AP_RAND_BAG_"]                = ApItems.giveRandomBag,
        ["^AP_RAND_ELECTRONICS_"]        = ApItems.giveRandomElectronics,
        ["^AP_RAND_JUNK_"]               = ApItems.giveJunk,
    }

    for pattern, fn in pairs(dispatch) do
        if string.match(msg, pattern) then
            fn(player, 1, num)
            return
        end
    end
    print("[AP] Unknown item msg: " .. msg)
end

local TYPE_NAME_MAP = {
    alarmclock        = "AlarmClock",
    alarmclockclothing= "AlarmClockClothing",
    weaponpart        = "WeaponPart",
    food              = "Food",
    clothing          = "Clothing",
    weapon            = "Weapon",
    literature        = "Literature",
    container         = "Container",
    drainable         = "Drainable",
    key               = "Key",
    normal            = "Normal",
    radio             = "Radio",
    moveable          = "Moveable",
    map               = "Map",
    animal            = "Animal",
    keyring           = "KeyRing",
}

local itemTypeCache = {}

local SKIP_CATEGORIES = { Corpse = true, Hidden = true, Generic = true }

local function isLoot(item)
    if item:isHidden() or item:getObsolete() then return false end
    local cat = item:getDisplayCategory()
    if cat and SKIP_CATEGORIES[tostring(cat)] then return false end
    local name = item:getName()
    if name == "APBackpack" then return false end
    if name:find("^Test") or name:find("DEBUG") or name:find("DEV_ITEM") then return false end
    return true
end

local function addTo(key, fullName)
    itemTypeCache[key] = itemTypeCache[key] or {}
    table.insert(itemTypeCache[key], fullName)
end

local cacheBuilt    = false

local function buildCache()
    if cacheBuilt then return end
    local allItems = getScriptManager():getAllItems()
    for i = 0, allItems:size() - 1 do
        local item = allItems:get(i)
        local itemType = item:getItemType()
        if itemType and isLoot(item) then
            local raw = tostring(itemType)
            local nameLower = raw:match(":(.+)$") or raw
            local resolved = TYPE_NAME_MAP[nameLower]
                    or (nameLower:sub(1,1):upper() .. nameLower:sub(2))
            addTo(resolved, item:getFullName())
            local cat = item:getDisplayCategory()
            if cat then addTo("cat:" .. tostring(cat), item:getFullName()) end
            if resolved == "Key" or (cat and tostring(cat) == "Junk" and resolved == "Normal"
                    and item:getActualWeight() <= 0.3) then
                addTo("junk", item:getFullName())
            end
        end
    end
    cacheBuilt = true
end

local function giveRandom(player, typeStr, minAmt, maxAmt, label)
    buildCache()
    local matching = itemTypeCache[typeStr]
    if type(typeStr) == "table" then
        matching = {}
        for _, key in ipairs(typeStr) do
            for _, name in ipairs(itemTypeCache[key] or {}) do table.insert(matching, name) end
        end
        typeStr = label
    end
    if not matching or #matching == 0 then
        print("[AP] No items of type " .. typeStr)
        return
    end
    local chosen = matching[ZombRand(#matching) + 1]
    local amount = ZombRand(maxAmt - minAmt + 1) + minAmt
    if ApBackpack and ApBackpack.giveItem then
        ApBackpack.giveItem(player, chosen, amount)
    else
        player:getInventory():AddItems(chosen, amount)
        apTrace("[AP] Gave " .. amount .. "x " .. chosen .. " (no Pouch)")
        if type(ApUI) == "table" and ApUI.addLogGlobal then
            ApUI.addLogGlobal("Received " .. (label or typeStr))
        end
    end
end

function ApItems.giveRandomFood(p, mn, mx)             giveRandom(p, "Food",               mn, mx, "Food") end
function ApItems.giveRandomCloth(p, mn, mx)            giveRandom(p, "Clothing",           mn, mx, "Clothing") end
function ApItems.giveRandomWeapons(p, mn, mx)          giveRandom(p, "Weapon",             mn, mx, "Weapon") end
function ApItems.giveRandomLiterature(p, mn, mx)       giveRandom(p, "Literature",         mn, mx, "Literature") end
function ApItems.giveRandomContainer(p, mn, mx)        giveRandom(p, "Container",          mn, mx, "Container") end
function ApItems.giveRandomDrainable(p, mn, mx)        giveRandom(p, "Drainable",          mn, mx, "Drainable") end
function ApItems.giveRandomKey(p, mn, mx)              giveRandom(p, "Key",                mn, mx, "Keys") end
function ApItems.giveRandomNormal(p, mn, mx)           giveRandom(p, "Normal",             mn, mx, "Item") end
function ApItems.giveRandomRadio(p, mn, mx)            giveRandom(p, "Radio",              mn, mx, "Radio") end
function ApItems.giveRandomAlarmClock(p, mn, mx)       giveRandom(p, "AlarmClock",         mn, mx, "Alarm Clock") end
function ApItems.giveRandomMoveable(p, mn, mx)         giveRandom(p, "Moveable",           mn, mx, "Furniture") end
function ApItems.giveRandomWeaponPart(p, mn, mx)       giveRandom(p, "WeaponPart",         mn, mx, "Weapon Part") end
function ApItems.giveRandomMap(p, mn, mx)              giveRandom(p, "Map",                mn, mx, "Map") end
function ApItems.giveRandomAlarmClockClothing(p,mn,mx) giveRandom(p, "AlarmClockClothing", mn, mx, "Alarm Clock Clothing") end
function ApItems.giveRandomMedic(p, mn, mx)            giveRandom(p, "cat:FirstAid",           mn, mx, "Medical Supplies") end
function ApItems.giveRandomAmmo(p, mn, mx)             giveRandom(p, "cat:Ammo",               mn, mx, "Ammo") end
function ApItems.giveRandomTool(p, mn, mx)             giveRandom(p, {"cat:Tool", "cat:ToolWeapon"}, mn, mx, "Tools") end
function ApItems.giveRandomExplosives(p, mn, mx)       giveRandom(p, "cat:Explosives",         mn, mx, "Explosives") end
function ApItems.giveRandomMaterial(p, mn, mx)         giveRandom(p, "cat:Material",           mn, mx, "Materials") end
function ApItems.giveRandomCarPart(p, mn, mx)          giveRandom(p, "cat:VehicleMaintenance", mn, mx, "Car Parts") end
function ApItems.giveRandomGardening(p, mn, mx)        giveRandom(p, "cat:Gardening",          mn, mx, "Gardening") end
function ApItems.giveRandomBag(p, mn, mx)              giveRandom(p, "cat:Bag",                mn, mx, "Bags") end
function ApItems.giveRandomElectronics(p, mn, mx)      giveRandom(p, "cat:Electronics",        mn, mx, "Electronics") end
function ApItems.giveJunk(p, mn, mx)                   giveRandom(p, "junk",                   mn, mx, "Junk") end

return ApItems
