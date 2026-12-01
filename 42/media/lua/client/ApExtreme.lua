require "TimedActions/ISEatFoodAction"
require "TimedActions/ISDrinkFluidAction"
require "TimedActions/ISTakeWaterAction"
require "TimedActions/ISDrinkFromBottle"

-- Only explains: the block itself is in Java
local function guard(action, lockedKind)
    local original = action.isValidStart
    action.isValidStart = function(self)
        local kind = apLockedFood and lockedKind(self)
        if kind then
            HaloTextHelper.addBadText(self.character, "Locked by Archipelago: " .. kind)
            return false
        end
        return original(self)
    end
end

guard(ISEatFoodAction,    function(a) return a.item and apLockedFood(a.item) end)
guard(ISDrinkFluidAction, function(a) return a.fluidContainer and apLockedFluid(a.fluidContainer) end)
guard(ISTakeWaterAction,  function(a) return not a.item and apLockedWater() end)
guard(ISDrinkFromBottle,  function(a)
    local fluids = a.item and a.item:getFluidContainer()
    return fluids and apLockedFluid(fluids)
end)
