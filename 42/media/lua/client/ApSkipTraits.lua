local function hookScreens()

    if MapSpawnSelect then
        local og = MapSpawnSelect.clickNext
        MapSpawnSelect.clickNext = function(self)
            if MainScreen.instance and MainScreen.instance.createWorld then
                self:saveGenParams()
            end

            if self.listbox and self.listbox.items and self.listbox.selected then
                local item = self.listbox.items[self.listbox.selected]
                if item and item.item then
                    if item.item.name == getText("UI_mapspawn_random") then
                        local roll = ZombRand((#self.listbox.items - 1)) + 1
                        self.listbox.selected = roll
                        item = self.listbox.items[self.listbox.selected]
                    end
                    self.selectedRegion = item.item.region
                    setSpawnRegion(self.selectedRegion.name)
                    getCore():setSelectedMap(tostring(self.selectedRegion.name))
                end
            end

            self:setVisible(false)

            if MainScreen.instance and MainScreen.instance.createWorld then
                getWorld():setWorld(sanitizeWorldName(self.textEntry:getText()))
            end

            if MainScreen.instance and MainScreen.instance.charCreationMain then
                MainScreen.instance.charCreationMain:setVisible(true, self.joyfocus)
            end
        end
    end

    if CoopMapSpawnSelect then
        CoopMapSpawnSelect.clickNext = function(self)
            if self.listbox and self.listbox.items and self.listbox.selected then
                local item = self.listbox.items[self.listbox.selected]
                if item and item.item then
                    self.selectedRegion = item.item.region
                    setSpawnRegion(self.selectedRegion.name)
                end
            end
            self:setVisible(false)
            if CoopCharacterCreation.instance and CoopCharacterCreation.instance.charCreationMain then
                CoopCharacterCreation.instance.charCreationMain:setVisible(true, self.joyfocus)
            elseif MainScreen.instance and MainScreen.instance.charCreationMain then
                MainScreen.instance.charCreationMain:setVisible(true, self.joyfocus)
            end
        end
    end

    if CharacterCreationMain then
        local og = CharacterCreationMain.onOptionMouseDown
        CharacterCreationMain.onOptionMouseDown = function(self, button, x, y)
            if button and button.internal == "BACK" then
                self:setVisible(false)
                if MainScreen.instance and MainScreen.instance.mapSpawnSelect then
                    MainScreen.instance.mapSpawnSelect:setVisible(true, self.joyfocus)
                end
            else
                og(self, button, x, y)
            end
        end
    end

    if CoopCharacterCreationMain then
        local og = CoopCharacterCreationMain.onOptionMouseDown
        CoopCharacterCreationMain.onOptionMouseDown = function(self, button, x, y)
            if button and button.internal == "BACK" then
                self:setVisible(false)
                if CoopMapSpawnSelect.instance then
                    CoopMapSpawnSelect.instance:setVisible(true, self.joyfocus)
                elseif MainScreen.instance and MainScreen.instance.mapSpawnSelect then
                    MainScreen.instance.mapSpawnSelect:setVisible(true, self.joyfocus)
                end
            else
                og(self, button, x, y)
            end
        end
    end

end

Events.OnGameBoot.Add(hookScreens)
