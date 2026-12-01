// SPDX-FileCopyrightText: Copyright The Thingsboard Authors
// SPDX-License-Identifier: Apache-2.0
import { Injectable } from '@angular/core';
import { TranslationObject } from '@ngx-translate/core';
import { mergeDeep } from '@core/utils';

/**
 * Key of the tenant resource of type "JS module" that holds the custom
 * translations: a JSON object with the translations per language, such as
 * {"en_US": {"custom": {"Mijn titel": "My title"}}, "de_DE": {...}}.
 */
export const CUSTOM_TRANSLATIONS_RESOURCE_KEY = 'custom-translations.json';

export const customTranslationsUrl = `/api/resource/js_module/tenant/${CUSTOM_TRANSLATIONS_RESOURCE_KEY}`;

export interface CustomTranslationsByLang {
  [lang: string]: TranslationObject;
}

/**
 * The translations a tenant adds to the bundled ones, for the texts of its
 * own dashboards and widgets (titles, labels and anything else that goes
 * through the "custom." prefix or an {i18n:key} pattern).
 *
 * They are loaded once the user is known, so this object keeps them for the
 * languages that are loaded later, and remembers which languages were loaded
 * before so those can be completed.
 */
@Injectable({ providedIn: 'root' })
export class CustomTranslations {

  private byLang: CustomTranslationsByLang = {};
  private loadedLangs = new Set<string>();

  /**
   * Replaces the custom translations. Returns the languages that are loaded
   * already and now have custom translations to add.
   */
  set(byLang: CustomTranslationsByLang): string[] {
    this.byLang = byLang && typeof byLang === 'object' && !Array.isArray(byLang) ? byLang : {};
    return Array.from(this.loadedLangs).filter((lang) => !!this.get(lang));
  }

  /**
   * The custom translations of a language: its own, or else those of the same
   * language in another region ("nl_BE" uses "nl_NL").
   */
  get(lang: string): TranslationObject | undefined {
    if (this.isTranslations(this.byLang[lang])) {
      return this.byLang[lang];
    }
    const language = lang.split('_')[0];
    const sameLanguage = Object.keys(this.byLang).find((other) => other.split('_')[0] === language);
    return sameLanguage && this.isTranslations(this.byLang[sameLanguage]) ? this.byLang[sameLanguage] : undefined;
  }

  /**
   * The bundled translations of a language with its custom translations on
   * top. Marks the language as loaded.
   */
  addTo(lang: string, bundled: TranslationObject): TranslationObject {
    this.loadedLangs.add(lang);
    const custom = this.get(lang);
    return custom ? mergeDeep({}, bundled, custom) : bundled;
  }

  private isTranslations(value: unknown): value is TranslationObject {
    return !!value && typeof value === 'object' && !Array.isArray(value);
  }
}
