require "ApUI"

local archipelagoBtn = nil

local function showIcon(open)
    if not archipelagoBtn then return end
    local icon = open and archipelagoBtn.iconOn or archipelagoBtn.iconOff
    if icon and archipelagoBtn.image ~= icon then archipelagoBtn:setImage(icon) end
end

Events.OnTick.Add(function()
    showIcon(ApUI.isOpen() or (apOverlayIsOpen and apOverlayIsOpen()))
end)

local wasInMenu = nil
-- OnTick does not run while paused
Events.OnPreUIDraw.Add(function()
    if not apOverlayHide then return end
    if getPlayer() and apTakeLuaRequest() then ApUI.show(true) end
    local menu = MainScreen and MainScreen.instance
    local inMenu = (menu and menu.inGame and menu:isVisible()) and true or false
    if inMenu ~= wasInMenu then
        wasInMenu = inMenu
        apOverlayHide(inMenu)
    end
end)

local function onArchipelagoMenu()
    if ApUI.isOpen() then
        ApUI.show(false)
    elseif not (apOverlayToggle and apOverlayToggle()) then
        ApUI.show(true)
    end
end

local function addArchipelagoButton()
    local playerData = getPlayerData(0)
    if not playerData then return end
    local equippedUI = playerData.equipped
    if not equippedUI or archipelagoBtn then return end

    local lowestY = 10
    local btnX    = 5
    for _, child in pairs(equippedUI.children) do
        if child.Type == "ISButton" then
            local bottom = child:getY() + child:getHeight()
            if bottom > lowestY then
                lowestY = bottom
                btnX    = child:getX()
            end
        end
    end

    local absX = equippedUI:getAbsoluteX() + btnX
    local absY = equippedUI:getAbsoluteY() + lowestY + 7

    archipelagoBtn = ISButton:new(absX, absY, 50, 36, "", nil, onArchipelagoMenu)
    archipelagoBtn:initialise()
    archipelagoBtn:instantiate()
    archipelagoBtn:addToUIManager()
    archipelagoBtn.isButton             = true
    archipelagoBtn.enable               = true
    archipelagoBtn.displayBackground    = false
    archipelagoBtn.borderColor          = {r=1,g=1,b=1,a=0}
    archipelagoBtn.backgroundColorMouseOver = {r=1,g=1,b=1,a=0.1}

    local iconOff = getTexture("media/textures/ui/archipelago_icon_2.png")
    local iconOn  = getTexture("media/textures/ui/archipelago_icon.png")
    if iconOff then archipelagoBtn.iconOff = iconOff end
    if iconOn  then archipelagoBtn.iconOn  = iconOn  end
    if iconOff then archipelagoBtn:setImage(iconOff) end
end

Events.OnGameStart.Add(addArchipelagoButton)

Events.OnGameStart.Add(function()
    if apEnterWorld then apEnterWorld() end
end)
