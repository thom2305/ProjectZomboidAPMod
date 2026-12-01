ApBackpack = {}

local ITEM_FULL_TYPE = "Base.APBackpack"
local MODDATA_KEY    = "apBackpackGiven"

local function findBag(player)
    if not player then return nil end
    if not player.getInventory then return nil end
    local inv = player:getInventory()
    if not inv then return nil end
    local items = inv:getItems()
    if not items then return nil end
    for i = 0, items:size() - 1 do
        local item = items:get(i)
        if item and item:getFullType() == ITEM_FULL_TYPE then
            return item
        end
    end
    return nil
end

local function giveBag(player)
    if not player then return end
    if findBag(player) then return end

    local bag = player:getInventory():AddItem(ITEM_FULL_TYPE)
    if not bag then
        print("[APBackpack] ERROR: Could not create item " .. ITEM_FULL_TYPE
            .. " is items_ap.txt loaded?")
        return
    end

    bag:setActualWeight(0)

    local modData = player:getModData()
    if modData then
        modData[MODDATA_KEY] = true
    end

    apTrace("[APBackpack] Pouch given to player: " .. tostring(player:getUsername()))

    if ApUI and ApUI.addLogGlobal then
        ApUI.addLogGlobal("Archipelago Pouch added to your inventory.")
    end
end

local TAGS_APPLIED_KEY = "apTagsApplied"

local function isStamped(item)
    local md = item and item:getModData()
    return md and md.apReward == true
end

local function stamp(item)
    local md = item and item:getModData()
    if md then md.apReward = true end
end

local function isEmptyContainerItem(item)
    if not item or not item.IsInventoryContainer or not item:IsInventoryContainer() then
        return false
    end
    local inner = item:getInventory()
    return inner ~= nil and inner:getItems():size() == 0
end

-- Called by the game (items_ap.txt)
function ApBackpack.canAcceptItem(container, item)
    if not item then return false end
    if isStamped(item) then return true end
    if isEmptyContainerItem(item) then
        stamp(item)
        return true
    end
    return false
end

local function showMessage(player, text)
    local ok = pcall(function() player:setHaloNote(text, 255, 200, 60, 400) end)
    if not ok then pcall(function() player:Say(text) end) end
    apTrace("[APBackpack] " .. text)
end

function ApBackpack.sweep(player)
    local bag = findBag(player)
    if not bag then return 0 end
    local pouchInv = bag:getInventory()
    if not pouchInv then return 0 end

    local items = pouchInv:getItems()
    local bagMd = bag:getModData()

    if bagMd and not bagMd[TAGS_APPLIED_KEY] then
        for i = 0, items:size() - 1 do stamp(items:get(i)) end
        bagMd[TAGS_APPLIED_KEY] = true
        return 0
    end

    local bad = {}
    for i = 0, items:size() - 1 do
        local item = items:get(i)
        if not isStamped(item) then
            if isEmptyContainerItem(item) then
                stamp(item)
            else
                bad[#bad + 1] = item
            end
        end
    end
    if #bad == 0 then return 0 end

    local inv = player:getInventory()
    local toInventory, toFloor = 0, 0
    for _, item in ipairs(bad) do
        pouchInv:Remove(item)
        local fits = true
        if inv.hasRoomFor then fits = inv:hasRoomFor(player, item) end
        local sq = player:getCurrentSquare()
        if fits or not sq then
            inv:AddItem(item)
            toInventory = toInventory + 1
        else
            sq:AddWorldInventoryItem(item, ZombRandFloat(0.1, 0.9), ZombRandFloat(0.1, 0.9), 0)
            toFloor = toFloor + 1
        end
    end

    local text
    if toFloor == 0 then
        text = "Items that are disallowed in the backpack have been moved to your inventory."
    elseif toInventory == 0 then
        text = "Items that are disallowed in the backpack have been dropped on the floor."
    else
        text = "Items that are disallowed in the backpack have been moved to your inventory and on the floor."
    end
    showMessage(player, text)
    return #bad
end

local function installRoomOverride()
    local ok, err = pcall(function()
        local mt = __classmetatables[ItemContainer.class].__index
        if mt.apPouchWrapped then return end
        local originalHasRoomFor = mt.hasRoomFor
        mt.hasRoomFor = function(self, ...)
            local owner = self:getContainingItem()
            if owner and owner:getFullType() == ITEM_FULL_TYPE then return true end
            for i = 1, select("#", ...) do
                local a = select(i, ...)
                if type(a) == "userdata" and a.getFullType and a:getFullType() == ITEM_FULL_TYPE then
                    return true
                end
            end
            return originalHasRoomFor(self, ...)
        end
        mt.apPouchWrapped = true
    end)
    if not ok then
        print("[APBackpack] hasRoomFor override FAILED: " .. tostring(err))
    end
end
installRoomOverride()

local WEIGHT_GETTERS = { "getWeight", "getUnequippedWeight", "getEquippedWeight",
                         "getActualWeight", "getHotbarEquippedWeight" }

local function installWeightOverride()
    local ok, err = pcall(function()
        local mt = __classmetatables[InventoryContainer.class].__index
        if mt.apPouchWeightWrapped then return end
        for _, name in ipairs(WEIGHT_GETTERS) do
            local original = mt[name]
            if type(original) == "function" then
                mt[name] = function(self, ...)
                    if self:getFullType() == ITEM_FULL_TYPE then return 0 end
                    return original(self, ...)
                end
            end
        end
        mt.apPouchWeightWrapped = true
    end)
    if not ok then
        print("[APBackpack] pouch weight override FAILED: " .. tostring(err))
    end
end
installWeightOverride()

local seenRev, lastPrint, pendingRewards = {}, {}, {}
local wearTries = {}
local unwornSweeps = {}
local REWEAR_DELAY_SWEEPS = 3
local forceSave = false

local function fingerprint(inv)
    local items = inv:getItems()
    local sum = 0
    for i = 0, items:size() - 1 do
        sum = (sum + items:get(i):getID()) % 1000000007
    end
    return items:size() .. ":" .. sum
end

local function store()
    return ModData.getOrCreate("APPouchStore")
end

local function storeSave(inv)
    local data = apPouchSerialize and apPouchSerialize(inv)
    if not data then return -1 end
    local st = store()
    if st.data == data then return st.rev or 0 end
    st.data = data
    st.rev = (st.rev or 0) + 1
    return st.rev
end

function ApBackpack.syncPouch(player, bag)
    if not (apPouchSerialize and apPouchDeserialize) then return false end
    local st = store()
    local rev = st.rev or 0
    local inv, id = bag:getInventory(), bag:getID()

    if seenRev[id] == nil then
        if st.data then
            if apPouchDeserialize(inv, st.data) < 0 then return false end
            apTrace("[APBackpack] Pouch loaded from the shared store.")
        else
            if storeSave(inv) < 0 then return false end
            apTrace("[APBackpack] Shared store was empty; stored this pouch's contents.")
        end
        seenRev[id], lastPrint[id] = store().rev or 0, fingerprint(inv)
        return true
    end

    if rev ~= seenRev[id] then
        if st.data and apPouchDeserialize(inv, st.data) >= 0 then
            seenRev[id], lastPrint[id] = rev, fingerprint(inv)
        end
        return true
    end

    local fp = fingerprint(inv)
    if fp ~= lastPrint[id] or forceSave then
        local newRev = storeSave(inv)
        if newRev >= 0 then seenRev[id], lastPrint[id] = newRev, fp end
    end
    return true
end

local function addToPouch(player, bag, fullType, amount)
    local inv = bag:getInventory()
    for _ = 1, amount do
        local newItem = inv:AddItem(fullType)
        if newItem then stamp(newItem) end
    end
    ApBackpack.syncPouch(player, bag)
    local label = fullType:match(":(.+)$") or fullType
    apTrace("[APBackpack] Gave " .. tostring(amount) .. "x " .. label .. " -> Pouch")
    if ApUI and ApUI.addLogGlobal then
        ApUI.addLogGlobal("Received " .. tostring(amount) .. "x " .. label)
    end
end

local function removeDroppedPouches(player)
    local sq = player:getCurrentSquare()
    local cell = getCell()
    if not sq or not cell then return end
    for dx = -2, 2 do
        for dy = -2, 2 do
            local s = cell:getGridSquare(sq:getX() + dx, sq:getY() + dy, sq:getZ())
            if s then
                local objs = s:getWorldObjects()
                for i = objs:size() - 1, 0, -1 do
                    local o = objs:get(i)
                    local item = o and o:getItem()
                    if item and item:getFullType() == ITEM_FULL_TYPE then
                        pcall(function() o:removeFromWorld(); o:removeFromSquare() end)
                        apTrace("[APBackpack] Removed a dropped pouch from the floor.")
                    end
                end
            end
        end
    end
end

function ApBackpack.maintain(player)
    if not player:getCurrentSquare() then return end
    local bag = findBag(player)
    if not bag then
        giveBag(player)
        removeDroppedPouches(player)
        return
    end

    if apPouchIsWorn then
        local id = bag:getID()
        if apPouchIsWorn(player, bag) then
            unwornSweeps[id], wearTries[id] = nil, nil
        else
            local busy = ISTimedActionQueue and ISTimedActionQueue.isPlayerDoingAction
                         and ISTimedActionQueue.isPlayerDoingAction(player)
            if busy then
                unwornSweeps[id] = 0
            else
                unwornSweeps[id] = (unwornSweeps[id] or 0) + 1
                if unwornSweeps[id] >= REWEAR_DELAY_SWEEPS then
                    wearTries[id] = (wearTries[id] or 0) + 1
                    if wearTries[id] <= 5 then
                        apWearPouch(player, bag)
                        pcall(function() ISInventoryPage.dirtyUI() end)
                        if wearTries[id] == 5 then
                            apTrace("[APBackpack] Could not keep the pouch worn after 5 tries; leaving it.")
                        end
                    end
                    unwornSweeps[id] = 0
                end
            end
        end
    end

    removeDroppedPouches(player)
    ApBackpack.sweep(player)
    if ApBackpack.syncPouch(player, bag) then
        local num = player:getPlayerNum()
        for i = #pendingRewards, 1, -1 do
            local r = pendingRewards[i]
            if r.playerNum == num then
                table.remove(pendingRewards, i)
                addToPouch(player, bag, r.fullType, r.amount)
            end
        end
    end
end

local sweepTicks = 0
Events.OnTick.Add(function()
    sweepTicks = sweepTicks + 1
    if sweepTicks < 30 then return end
    sweepTicks = 0
    for i = 0, getNumActivePlayers() - 1 do
        local p = getSpecificPlayer(i)
        if p and p.getInventory and p:getInventory() and not p:isDead() then
            local ok, err = pcall(ApBackpack.maintain, p)
            if not ok then print("[APBackpack] maintain error: " .. tostring(err)) end
        end
    end
    forceSave = false
end)

Events.EveryOneMinute.Add(function() forceSave = true end)

function ApBackpack.giveItem(player, fullType, amount)
    if not player then return end
    amount = amount or 1

    local bag = findBag(player)
    if bag and ApBackpack.syncPouch(player, bag) then
        addToPouch(player, bag, fullType, amount)
    else
        pendingRewards[#pendingRewards + 1] =
            { playerNum = player:getPlayerNum(), fullType = fullType, amount = amount }
        apTrace("[APBackpack] Pouch not ready; " .. tostring(amount) .. "x " .. fullType .. " is waiting.")
    end
end

function ApBackpack.ensureBag(player)
    if not player then return end
    if not player.getInventory then return end
    if not player:getInventory() then return end
    if findBag(player) then return end
    giveBag(player)
end

local function onCreatePlayer(playerIndex, player)
    local ticks = 0
    local function tryGive()
        ticks = ticks + 1
        if ticks < 10 then return end
        local p = player or getSpecificPlayer(playerIndex or 0)
        if p and p.getInventory and p:getInventory() then
            ApBackpack.ensureBag(p)
            Events.OnTick.Remove(tryGive)
        elseif ticks > 60 then
            print("[APBackpack] Gave up waiting for player to initialise.")
            Events.OnTick.Remove(tryGive)
        end
    end
    Events.OnTick.Add(tryGive)
end

Events.OnCreatePlayer.Add(onCreatePlayer)

Events.OnApConnected.Add(function()
    for i = 0, getNumActivePlayers() - 1 do
        ApBackpack.ensureBag(getSpecificPlayer(i))
    end
end)

if apRegisterPouchSlot then
    apRegisterPouchSlot()
else
    print("[APBackpack] WARNING: apRegisterPouchSlot not available yet - bridge not loaded?")
end
