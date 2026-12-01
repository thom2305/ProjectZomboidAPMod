local AP = {}
AP.connected    = false
AP.receivingXP  = false
AP.receivingLvl = false
AP.needSetup    = false
AP.dumped       = false

function apTrace(text)
    if apLogDetail then apLogDetail(text) end
end

local function forEachPlayer(fn)
    for i = 0, getNumActivePlayers() - 1 do
        local p = getSpecificPlayer(i)
        if p then fn(p) end
    end
end

-- Java adds the kills of previous characters
local function sendKills()
    local player = getSpecificPlayer(0)
    if not player then return end
    apSend("KILLCNT:" .. tostring(player:getZombieKills()) .. ":" .. tostring(player:getOnlineID()))
end

local function onZombieDead(zombie)
    sendKills()
end

local function onAddXP(character, perk, amount)
    if AP.receivingXP or AP.receivingLvl then return end
    if apIsGivingXp and apIsGivingXp() then return end
    if not amount or amount <= 0 then return end
    local perkName = tostring(perk:getType())
    local uid      = tostring(character:getOnlineID())
    AP.receivingXP = true
    character:getXp():AddXP(perk, -amount, false, false, false)
    AP.receivingXP = false
    apSend("PZ_ADDXP_" .. perkName .. "_" .. tostring(amount) .. "_" .. uid)
end

local function onLevelPerk(character, perk, level)
    if AP.receivingLvl then return end
    apTrace("[AP] Leveled " .. tostring(perk:getType()) .. " to " .. tostring(level))
end

local function setupCharacter(player)
    if not player or player:isDead() then return true end
    local md = player:getModData()
    if not md then return false end
    if md.apCleaned then return true end
    if not apCleanPlayerTraits(player) then return false end
    md.apCleaned      = true
    if not md.apStatsZeroed then
        for _, skillName in ipairs({"Fitness", "Strength"}) do
            local perk = apResolvePerk and apResolvePerk(skillName)
            if perk then
                local okLevel, errLevel = pcall(function() player:setPerkLevelDebug(perk, 0) end)
                local okXp,    errXp    = pcall(function() player:getXp():setXPToLevel(perk, 0) end)
                apTrace("[AP] " .. skillName .. " reset to 0 (level " .. tostring(okLevel and "ok" or errLevel)
                      .. ", xp " .. tostring(okXp and "ok" or errXp) .. "), now level "
                      .. tostring(player:getPerkLevel(perk)))
            else
                print("[AP] Could not resolve perk " .. skillName .. " to reset it.")
            end
        end
        md.apStatsZeroed = true
    end
    md.apSkillApplied = md.apSkillApplied or {}
    apReplay()
    apTrace("[AP] Character set up; replaying " .. tostring(apActionsPending()) .. " queued actions.")
    if ApUI and ApUI.addLogGlobal then
        ApUI.addLogGlobal("New character: replaying received items...")
    end
    return true
end

local function setupAllCharacters()
    local allDone = true
    forEachPlayer(function(p)
        if not setupCharacter(p) then allDone = false end
    end)
    return allDone
end

local setupTicks = 0

local function onTick()
    if apTickActions then apTickActions() end
    if AP.connected and AP.needSetup then
        setupTicks = setupTicks + 1
        if setupTicks >= 10 then
            setupTicks = 0
            if setupAllCharacters() then AP.needSetup = false end
        end
    end
end
Events.OnTick.Add(onTick)

Events.OnCreatePlayer.Add(function() AP.needSetup = true end)

local VHS_CATEGORIES = {"Retail-VHS", "Home-VHS", "CDs"}
local watchedVhs = {}
local vhsTickCounter = 0
local vhsMediaCache = nil

local function checkVhsCompletion()
    vhsTickCounter = vhsTickCounter + 1
    if vhsTickCounter < 60 then return end
    vhsTickCounter = 0
    local player = getSpecificPlayer(0)
    if not player then return end
    if not vhsMediaCache then
        local rm = getZomboidRadio() and getZomboidRadio():getRecordedMedia()
        if not rm then return end
        vhsMediaCache = {}
        for _, cat in ipairs(VHS_CATEGORIES) do
            local list = rm:getAllMediaForCategory(cat)
            if list then
                for i = 0, list:size() - 1 do
                    table.insert(vhsMediaCache, list:get(i))
                end
            end
        end
    end
    for _, media in ipairs(vhsMediaCache) do
        local id = media:getId()
        if id and not watchedVhs[id] then
            local done = true
            for j = 0, media:getLineCount() - 1 do
                local line = media:getLine(j)
                if line and not player:isKnownMediaLine(line:getTextGuid()) then
                    done = false
                    break
                end
            end
            if done and media:getLineCount() > 0 then
                watchedVhs[id] = true
                apSend("PZ_FINISHMEDIA_" .. id)
                apTrace("[AP] Tape or CD finished: " .. id)
            end
        end
    end
end

local knownLiterature = {}

local function isSkillName(skilled)
    return skilled ~= nil and tostring(skilled) ~= "" and tostring(skilled) ~= "nil"
end

local function installAnyLevelBooks()
    local ok, err = pcall(function()
        local mt = __classmetatables[Literature.class].__index
        if mt.apAnyLevelWrapped then return end
        local ogLvl, ogMax = mt.getLvlSkillTrained, mt.getMaxLevelTrained
        mt.getLvlSkillTrained = function(self)
            local v = ogLvl(self)
            if AP.connected and v ~= -1 then return 1 end
            return v
        end
        mt.getMaxLevelTrained = function(self)
            local v = ogMax(self)
            if AP.connected and v ~= -1 then return 99 end
            return v
        end
        mt.apAnyLevelWrapped = true
    end)
    if not ok then print("[AP] Any-level books override FAILED: " .. tostring(err)) end
end
installAnyLevelBooks()

local function readMediaId(item)
    local md = item:hasModData() and item:getModData() or nil
    if not md then return nil end
    local t = item:getType()
    if (t:find("^Flier") or t:find("^Brochure")) and md.printMedia and md.printMedia.id then
        return "print:" .. tostring(md.printMedia.id)
    end
    if t:find("^ComicBook") and md.literatureTitle then
        return "comic:" .. (tostring(md.literatureTitle):gsub("#%d+$", ""))
    end
    return nil
end

local function hookISReadABook()
    if not ISReadABook then return end
    local ogCheck = ISReadABook.checkMultiplier
    ISReadABook.checkMultiplier = function(self)
        if AP.connected then return end
        return ogCheck(self)
    end
    local og = ISReadABook.complete
    ISReadABook.complete = function(self)
        local recipeSnap
        if AP.connected and apRecipeSnapshot and self.character then
            recipeSnap = apRecipeSnapshot(self.character)
        end
        local fullType, skilled, perk, xpMap, saved, mediaId
        if AP.connected and self.item then
            fullType = self.item:getFullType()
            mediaId = readMediaId(self.item)
            skilled = self.item:getSkillTrained()
            if isSkillName(skilled) then
                perk = apResolvePerk(tostring(skilled))
                if perk then
                    xpMap = self.character:getXp():getMultiplierMap()
                    if xpMap then saved = xpMap:get(perk) end
                end
            end
        end

        local result = og(self)

        if recipeSnap and apRecipeRestore then apRecipeRestore(self.character, recipeSnap, fullType) end

        if xpMap and perk then
            if saved ~= nil then xpMap:put(perk, saved) else xpMap:remove(perk) end
        end

        if mediaId and result ~= false then
            apSend("PZ_FINISHMEDIA_" .. mediaId)
            apTrace("[AP] Media read: " .. mediaId)
        end

        if fullType and not knownLiterature[fullType] and result ~= false then
            knownLiterature[fullType] = true
            if isSkillName(skilled) then
                apSend("PZ_FINISHBOOK_" .. fullType .. "_" .. fullType)
                apTrace("[AP] Book read: " .. fullType)
            else
                apSend("PZ_FINISHMAG_" .. fullType .. "_" .. fullType)
                apTrace("[AP] Magazine read: " .. fullType)
            end
        end
        return result
    end
end

Events.OnGameBoot.Add(hookISReadABook)

local function applyProgressiveSkill(skillName, level)
    local perk = apResolvePerk(skillName)
    if not perk then
        print("[AP] Unknown perk for progressive skill: " .. tostring(skillName))
        return
    end
    forEachPlayer(function(p)
        local md = p:getModData()
        if not md or p:isDead() then return end
        md.apSkillApplied = md.apSkillApplied or {}
        local done = md.apSkillApplied[skillName] or 0
        if level > done then
            AP.receivingLvl = true
            local ok, err = pcall(function()
                for _ = done + 1, level do p:LevelPerk(perk) end
            end)
            AP.receivingLvl = false
            if ok then
                md.apSkillApplied[skillName] = level
                apTrace("[AP] Leveled " .. skillName .. " to " .. level)
            else
                print("[AP] LevelPerk failed for " .. skillName .. ": " .. tostring(err))
            end
        end
    end)
    if ApUI and ApUI.addLogGlobal then
        ApUI.addLogGlobal("Skill unlocked: " .. skillName .. " Lv." .. tostring(level))
    end
end

local function onApItemReceived(itemMsg)
    if itemMsg:sub(1, 20) == "AP_DEATHLINK_NOTIFY_" then
        local cause = itemMsg:sub(21)
        if ApUI and ApUI.addLogGlobal then ApUI.addLogGlobal("DeathLink: " .. cause) end
        return
    end

    if itemMsg:sub(1, 15) == "AP_TRAP_NOTIFY_" then
        local traitName = itemMsg:sub(16)
        if ApTraps and ApTraps.trigger then ApTraps.trigger(traitName) end
        return
    end

    if itemMsg:sub(1, 10) == "AP_XPMULT_" then
        local skillName, tier, mult = itemMsg:sub(11):match("^(.+)_(%d+)_([%d%.]+)$")
        if skillName then
            apTrace("[AP] XP multiplier for " .. skillName .. ": tier " .. tier .. " (x" .. mult .. ")")
            if ApUI and ApUI.addLogGlobal then
                ApUI.addLogGlobal("Progressive " .. skillName .. " Multiplier: x" .. mult)
            end
        end
        return
    end

    if itemMsg:sub(1, 11) == "AP_UTILMSG_" then
        local text = itemMsg:sub(12)
        apTrace("[AP] " .. text)
        if ApUI and ApUI.addLogGlobal then ApUI.addLogGlobal(text) end
        if apConsolePrint then apConsolePrint(text) end
        return
    end

    if itemMsg:sub(1, 21) == "AP_PROGRESSIVE_SKILL_" then
        local skillName, level = itemMsg:sub(22):match("^(.+)_(%d+)$")
        if skillName and level then applyProgressiveSkill(skillName, tonumber(level)) end
        return
    end

    if ApItems and ApItems.dispatch then
        ApItems.dispatch(itemMsg)
    end
end

local function listen(on)
    local add = on and "Add" or "Remove"
    if on then
        Events.OnZombieDead.Remove(onZombieDead)
        Events.AddXP.Remove(onAddXP)
        Events.LevelPerk.Remove(onLevelPerk)
        Events.EveryOneMinute.Remove(sendKills)
        Events.OnTick.Remove(checkVhsCompletion)
    end
    Events.OnZombieDead[add](onZombieDead)
    Events.AddXP[add](onAddXP)
    Events.LevelPerk[add](onLevelPerk)
    Events.EveryOneMinute[add](sendKills)
    Events.OnTick[add](checkVhsCompletion)
end

local function runNameDump()
    if AP.dumped or not apDumpNames or not (apDebugEnabled and apDebugEnabled()) then return end
    AP.dumped = true
    apDumpNames()
end
Events.OnGameStart.Add(runNameDump)

local function onApConnected()
    AP.connected = true
    AP.needSetup = true
    apResetWater()
    apResetElec()
    listen(true)
    runNameDump()
end

local function onApOffline()
    AP.connected = true
    AP.needSetup = true
    apResetWater()
    apResetElec()
    listen(true)
end

local function onApDisconnected()
    AP.connected = false
    vhsMediaCache = nil
    listen(false)
end

Events.OnPlayerDeath.Add(function(player)
    if not AP.connected then return end
    local name = player:getUsername()
    if not name or name == "" then name = "Survivor" end
    apSend("PZ_DEATHLINK:" .. tostring(player:getOnlineID()) .. ":" .. tostring(name))
end)

Events.OnApConnected.Add(onApConnected)
Events.OnApOffline.Add(onApOffline)
Events.OnApDisconnected.Add(onApDisconnected)
Events.OnSave.Add(function() if apFlushSave then apFlushSave() end end)
Events.OnApItemReceived.Add(onApItemReceived)

ApSharedModule = AP


return AP
