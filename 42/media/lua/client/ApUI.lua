require "ISUI/ISPanel"
require "ISUI/ISRichTextPanel"
require "ISUI/ISButton"
require "ISUI/ISTextEntryBox"
require "ISUI/ISLabel"
require "ISUI/ISTickBox"

-- Fallback for the ImGui window
ApUI = ISPanel:derive("ApUI")

local instance = nil

local PAD, FIELD_H, LABEL_W, BTN_W, BTN_H = 12, 24, 80, 110, 26
local LOG_LINES = 100

function ApUI:getInstance()
    if not instance then
        local W, H = 560, 480
        local x = math.floor((getCore():getScreenWidth()  - W) / 2)
        local y = math.floor((getCore():getScreenHeight() - H) / 2)
        instance = ApUI:new(x, y, W, H)
        instance:initialise()
        instance:instantiate()
        instance:setVisible(false)
    end
    return instance
end

function ApUI.isOpen()
    return instance ~= nil and instance:isVisible()
end

function ApUI.show(open)
    local ui = ApUI:getInstance()
    if open == ui:isVisible() then return end
    ui:setVisible(open)
    if open then
        ui:addToUIManager()
        ui:bringToTop()
    else
        ui:removeFromUIManager()
    end
end

function ApUI:new(x, y, w, h)
    local o = ISPanel:new(x, y, w, h)
    setmetatable(o, self)
    self.__index      = self
    o.backgroundColor = {r=0.05, g=0.05, b=0.05, a=0.92}
    o.borderColor     = {r=0.5,  g=0.5,  b=0.5,  a=1}
    o.moveWithMouse   = true
    return o
end

function ApUI:createChildren()
    ISPanel.createChildren(self)
    local y    = PAD
    local midW = self.width - PAD * 2

    self:addLabel(PAD, y, "Archipelago", UIFont.Medium)
    y = y + 28

    self:addLabel(PAD, y + 4, "Host:Port")
    self.hostEntry = self:addEntry(PAD + LABEL_W, y, midW - LABEL_W)
    y = y + FIELD_H + 6
    self:addLabel(PAD, y + 4, "Slot Name")
    self.slotEntry = self:addEntry(PAD + LABEL_W, y, midW - LABEL_W)
    y = y + FIELD_H + 6
    self:addLabel(PAD, y + 4, "Password")
    self.passEntry = self:addEntry(PAD + LABEL_W, y, midW - LABEL_W)
    self.passEntry:setMasked(true)
    y = y + FIELD_H + 6

    self.ticks = ISTickBox:new(PAD + LABEL_W, y, 200, 20, "", self, ApUI.onTick)
    self.ticks:initialise()
    self.ticks:addOption("Remember login for this save")
    self.ticks:addOption("Autoconnect")
    self:addChild(self.ticks)
    y = y + self.ticks:getHeight() + 6

    self.statusLabel = self:addLabel(PAD, y, "Not connected.")
    y = y + 22

    local bottom = self.height - PAD - BTN_H
    self.lineEntry = self:addEntry(PAD, bottom - 6 - FIELD_H, midW)
    self.lineEntry.onCommandEntered = function() self:onLine() end

    self.logPanel = ISRichTextPanel:new(PAD, y, midW, bottom - 12 - FIELD_H - y)
    self.logPanel:initialise()
    self.logPanel:instantiate()
    self.logPanel.autosetheight = false
    self.logPanel.clip          = true
    self.logPanel:addScrollBars()
    self:addChild(self.logPanel)

    self.connectBtn    = self:addButton(PAD,                     bottom, "Connect",    ApUI.onConnectClick)
    self.disconnectBtn = self:addButton(PAD * 2 + BTN_W,         bottom, "Disconnect", ApUI.onDisconnectClick)
    self.closeBtn      = self:addButton(self.width - PAD - BTN_W, bottom, "Close",     function() ApUI.show(false) end)
end

function ApUI:addLabel(x, y, text, font)
    local l = ISLabel:new(x, y, 18, text, 0.85, 0.85, 0.85, 1, font or UIFont.Small, true)
    l:initialise()
    self:addChild(l)
    return l
end

function ApUI:addEntry(x, y, w)
    local e = ISTextEntryBox:new("", x, y, w, FIELD_H)
    e:initialise(); e:instantiate()
    e.borderColor = {r=0.4, g=0.4, b=0.4, a=1}
    self:addChild(e)
    return e
end

function ApUI:addButton(x, y, text, onClick)
    local b = ISButton:new(x, y, BTN_W, BTN_H, text, self, onClick)
    b:initialise(); b:instantiate()
    self:addChild(b)
    return b
end

function ApUI:sendLogin()
    apLoginSet(self.hostEntry:getText(), self.slotEntry:getText(), self.passEntry:getText())
end

function ApUI:onConnectClick()
    if not apLoginConnect then return end
    self:sendLogin()
    apLoginConnect()
end

function ApUI:onDisconnectClick()
    if apConsoleSubmit then apConsoleSubmit("/disconnect") end
end

function ApUI:onLine()
    if not apConsoleSubmit then return end
    self:sendLogin()
    apConsoleSubmit(self.lineEntry:getText())
    self.lineEntry:setText("")
end

function ApUI:onTick(index, selected)
    if not apLoginSetRemember then return end
    if index == 1 then apLoginSetRemember(selected and true or false)
    else apLoginSetAuto(selected and true or false) end
end

local STATES = {
    NOT_CONNECTED = {"Not connected.", 0.7, 0.7, 0.7},
    CONNECTING    = {"Connecting...",  1,   0.8, 0.2},
    CONNECTED     = {"Connected",      0.4, 1,   0.4},
    OFFLINE       = {"Offline",        1,   0.6, 0.2},
}

function ApUI:refresh()
    if not apState then
        self.statusLabel:setName("The Java part of the mod is not loaded: is ZombieBuddy installed and the mod allowed?")
        self.connectBtn:setEnable(false)
        self.disconnectBtn:setEnable(false)
        return
    end
    local state = apState()
    local s = STATES[state]
    local text = s[1]
    if state == "OFFLINE" then
        text = string.format("Offline (%d checks waiting)", apWaitingChecks())
    end
    self.statusLabel:setName(text)
    self.statusLabel.r, self.statusLabel.g, self.statusLabel.b = s[2], s[3], s[4]
    self.connectBtn:setTitle(state == "OFFLINE" and "Reconnect" or "Connect")
    self.connectBtn:setEnable(state == "NOT_CONNECTED" or state == "OFFLINE")
    self.disconnectBtn:setEnable(state ~= "NOT_CONNECTED")

    if self.loginVersion ~= apLoginVersion() then
        self.loginVersion = apLoginVersion()
        self.hostEntry:setText(apLoginField("host"))
        self.slotEntry:setText(apLoginField("slot"))
        self.passEntry:setText(apLoginField("password"))
    end
    self.ticks:setSelected(1, apLoginRemember())
    self.ticks:setSelected(2, apLoginAuto())
    self.ticks:disableOption("Autoconnect", not apLoginRemember())

    if self.consoleVersion ~= apConsoleVersion() then
        self.consoleVersion = apConsoleVersion()
        self.logPanel:setText(apConsoleText(LOG_LINES))
        self.logPanel:paginate()
        self.logPanel:setYScroll(math.min(0, self.logPanel:getHeight() - self.logPanel:getScrollHeight()))
    end
end

function ApUI:prerender()
    self:refresh()
    ISPanel.prerender(self)
end

function ApUI.addLogGlobal(text)
    if ApUI.isOpen() and apConsolePrint then apConsolePrint(tostring(text)) end
end

local function onLeaveGame()
    if type(apShutdown) == "function" then apShutdown() end
    if apLeaveWorld then apLeaveWorld() end
    if apOverlayClose then apOverlayClose() end
    if instance then
        instance:setVisible(false)
        instance:removeFromUIManager()
        instance = nil
    end
end
if Events.OnMainMenuEnter then
    Events.OnMainMenuEnter.Add(onLeaveGame)
else
    print("[AP] Events.OnMainMenuEnter not available - AP stays connected after leaving to the menu.")
end
