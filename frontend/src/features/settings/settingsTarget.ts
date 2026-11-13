import { createContext, useContext } from 'react';
import type { SettingsSectionId } from './settingsIndex';

export interface SettingJump {
  id: string;
  section: SettingsSectionId;
  nonce: number;
}

export interface SettingsTargetState {
  jump: SettingJump | null;
  highlighted: string | null;
  reached: (jump: SettingJump) => void;
}

export const SettingsTargetContext = createContext<SettingsTargetState>({
  jump: null,
  highlighted: null,
  reached: () => undefined,
});

export const useSettingsTarget = () => useContext(SettingsTargetContext);
