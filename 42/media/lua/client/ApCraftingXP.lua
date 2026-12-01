local AP = nil
Events.OnGameStart.Add(function() AP = ApSharedModule end)

local PRACTICE_RECIPES = {
    {
        name  = "AP Practice: Carpentry",
        skill = "Carpentry",
        xp    = 25,
        items = { {item="Base.Plank", count=2, consume=true}, {item="Base.Hammer", count=1, consume=false} },
    },
    {
        name  = "AP Practice: Electricity",
        skill = "Electricity",
        xp    = 25,
        items = { {item="Base.ElectronicsScrap", count=2, consume=true}, {item="Base.Screwdriver", count=1, consume=false} },
    },
    {
        name  = "AP Practice: MetalWelding",
        skill = "MetalWelding",
        xp    = 25,
        items = { {item="Base.ScrapMetal", count=2, consume=true}, {item="Base.BlowTorch", count=1, consume=false} },
    },
    {
        name  = "AP Practice: Blacksmith",
        skill = "Blacksmith",
        xp    = 25,
        items = { {item="Base.ScrapMetal", count=2, consume=true}, {item="Base.Hammer", count=1, consume=false} },
    },
    {
        name  = "AP Practice: Cooking",
        skill = "Cooking",
        xp    = 25,
        items = { {item="Base.Potato", count=1, consume=true}, {item="Base.Pot", count=1, consume=false} },
    },
    {
        name  = "AP Practice: Tailoring",
        skill = "Tailoring",
        xp    = 25,
        items = { {item="Base.RippedSheets", count=2, consume=true}, {item="Base.Needle", count=1, consume=false} },
    },
    {
        name  = "AP Practice: Mechanics",
        skill = "Mechanics",
        xp    = 25,
        items = { {item="Base.ScrapMetal", count=1, consume=true}, {item="Base.ScrewsBox", count=1, consume=true}, {item="Base.Wrench", count=1, consume=false} },
    },
    {
        name  = "AP Practice: Farming",
        skill = "Farming",
        xp    = 25,
        items = { {item="Base.Fertilizer", count=1, consume=true}, {item="Base.MasonsTrowel_Wood", count=1, consume=false} },
    },
    {
        name  = "AP Practice: Fishing",
        skill = "Fishing",
        xp    = 25,
        items = { {item="Base.FishingHook", count=2, consume=true}, {item="Base.FishingLine", count=1, consume=false} },
    },
    {
        name  = "AP Practice: Trapping",
        skill = "Trapping",
        xp    = 25,
        items = { {item="Base.Wire", count=2, consume=true} },
    },
    {
        name  = "AP Practice: Foraging",
        skill = "Foraging",
        xp    = 20,
        items = { {item="Base.DirtBag", count=1, consume=true} },
    },
    {
        name  = "AP Practice: Doctor",
        skill = "Doctor",
        xp    = 25,
        items = { {item="Base.Bandage", count=2, consume=true}, {item="Base.Tweezers", count=1, consume=false} },
    },
    {
        name  = "AP Practice: Carpentry (Advanced)",
        skill = "Carpentry",
        xp    = 50,
        items = { {item="Base.Plank", count=4, consume=true}, {item="Base.Nails", count=4, consume=true}, {item="Base.Hammer", count=1, consume=false} },
    },
    {
        name  = "AP Practice: Masonry",
        skill = "Masonry",
        xp    = 25,
        items = { {item="Base.Stone2", count=3, consume=true}, {item="Base.MasonsTrowel_Wood", count=1, consume=false} },
    },
    {
        name  = "AP Practice: FlintKnapping",
        skill = "FlintKnapping",
        xp    = 25,
        items = { {item="Base.FlintNodule", count=2, consume=true}, {item="Base.Saw_Flint", count=1, consume=false} },
    },
    {
        name  = "AP Practice: Carving",
        skill = "Carving",
        xp    = 25,
        items = { {item="Base.TreeBranch2", count=2, consume=true}, {item="Base.HuntingKnife", count=1, consume=false} },
    },
    {
        name  = "AP Practice: Pottery",
        skill = "Pottery",
        xp    = 25,
        items = { {item="Base.Clay", count=2, consume=true} },
    },
    {
        name  = "AP Practice: Glassmaking",
        skill = "Glassmaking",
        xp    = 25,
        items = { {item="Base.Sandbag", count=2, consume=true} },
    },
}

local function canCraft(player, recipe)
    local inv = player:getInventory()
    for _, req in ipairs(recipe.items) do
        local count = inv:getCountType(req.item)
        if count < req.count then return false end
    end
    return true
end

local function doCraft(player, recipe)
    if not AP.connected then
        apTrace("[APCraft] Not connected to AP, cannot craft.")
        return
    end
    if not canCraft(player, recipe) then
        apTrace("[APCraft] Missing items for: " .. recipe.name)
        return
    end
    local inv = player:getInventory()
    for _, req in ipairs(recipe.items) do
        if req.consume then
            for i = 1, req.count do
                local item = inv:getFirstTypeRecurse(req.item)
                if item then inv:Remove(item) end
            end
        end
    end
    local perk = apResolvePerk(recipe.skill)
    if not perk then
        print("[APCraft] Unknown skill: " .. recipe.skill)
        return
    end
    player:getXp():AddXP(perk, recipe.xp, false, false, false)
    apTrace("[APCraft] " .. recipe.name .. " -> +" .. recipe.xp .. " " .. recipe.skill .. " XP sent to AP")
end

local function addAPCraftMenu(playerIndex, context, worldobjects, test)
    if not AP or not AP.connected then return end
    local player = getSpecificPlayer(playerIndex)
    if not player then return end

    local craftable = {}
    for _, recipe in ipairs(PRACTICE_RECIPES) do
        if canCraft(player, recipe) then
            table.insert(craftable, recipe)
        end
    end

    if #craftable == 0 then return end

    local subMenu = context:addOption("AP Practice Crafting", worldobjects, nil)
    local subContext = ISContextMenu:getNew(context)
    context:addSubMenu(subMenu, subContext)

    for _, recipe in ipairs(craftable) do
        local r = recipe
        subContext:addOption(r.name .. " (+" .. r.xp .. " " .. r.skill .. " XP)", worldobjects, function()
            doCraft(player, r)
        end)
    end
end

Events.OnFillInventoryObjectContextMenu.Add(addAPCraftMenu)

