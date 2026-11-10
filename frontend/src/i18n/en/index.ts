import { app } from './app';
import { auth } from './auth';
import { common } from './common';
import { landing } from './landing';
import { repos } from './repos';
import { settings } from './settings';

export const en = { common, app, landing, auth, repos, settings } as const;
