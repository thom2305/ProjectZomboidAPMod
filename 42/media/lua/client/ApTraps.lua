ApTraps = {}

local trapTimers  = {}

local function makeTrapTick(traitName)
    local fn
    fn = function()
        local timer = trapTimers[traitName]
        if not timer then return end
        timer.count = timer.count - 1
        local p = getSpecificPlayer(0)
        if p and not p:isDead() then
            apJumpscare()
        end
        if timer.count <= 0 then
            Events.EveryOneMinute.Remove(fn)
            trapTimers[traitName] = nil
        end
    end
    return fn
end

function ApTraps.trigger(traitName)
    local player = getSpecificPlayer(0)
    if not player or player:isDead() then return end
    apJumpscare()
    local timer = { count = 4, fn = makeTrapTick(traitName) }
    trapTimers[traitName] = timer
    Events.EveryOneMinute.Add(timer.fn)
    if ApUI and ApUI.addLogGlobal then
        ApUI.addLogGlobal("Trap triggered: " .. traitName)
    end
    apTrace("[AP Trap] All effects triggered for: " .. traitName)
end

