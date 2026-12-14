import fs from 'node:fs/promises';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import {
  ANDROID_RELEASE_PAGE_FALLBACK,
  ANDROID_VERSION_MANIFEST_URLS,
  fetchLatestAndroidRelease,
} from '@/core/androidRelease';
import {
  getGrammarTagLabel,
  getTextbookFullLabel,
  getTextbookShortLabel,
} from '@/core/labels';
import { normalizeDisplayCjk } from '@/core/unicode';

const ROOT_APP_VERSION_PATH = path.resolve(process.cwd(), '../app-version.json');

describe('Android v1.0.1 Parity: CJK Display Normalization, Labels & Release Manifest', () => {
  it('normalizes Ext-B Shuowen radicals, Kangxi radicals, and IDS operators for display', () => {
    // Exact 4 Ext-B fallbacks from UnicodeSpan.kt
    expect(normalizeDisplayCjk('𠬞𨸏𦥑𪞶')).toBe('廾阜臼白');
    // Kangxi radicals U+2F00..U+2FD5 (一 / 艸 / 阜 / 金 / 龜)
    expect(normalizeDisplayCjk('\u2F00\u2F8B\u2FA9\u2FA6\u2FD4')).toBe('一艸阜金龜');
    // IDS operators U+2FF0..U+2FFB stripped cleanly
    expect(normalizeDisplayCjk('⿰亻尔')).toBe('亻尔');
    expect(normalizeDisplayCjk('⿱艹化')).toBe('艹化');
    // Preserves normal CJK characters
    expect(normalizeDisplayCjk('从𠬞从斤。持斤，并力之貌。')).toBe('从廾从斤。持斤，并力之貌。');
  });

  it('maps all 24 grammar tags and all 11 TongBian textbook volumes consistently with Android', () => {
    const tags = [
      'tongjia',
      'gujin_yiyi',
      'pianyi_fuci',
      'cilei_huoyong',
      'ming_zuo_dong',
      'ming_zuo_zhuang',
      'xing_zuo_dong',
      'xing_zuo_ming',
      'dong_zuo_ming',
      'shidong',
      'yidong',
      'weidong',
      'panduanju',
      'beidongju',
      'shenglueju',
      'daozhuangju',
      'binyu_qianzhi',
      'dingyu_houzhi',
      'zhuangyu_houzhi',
      'zhuwei_daozhuang',
      'guding_jushi',
      'xuci_usage',
      'special_syntax',
      'shici_usage',
    ];
    for (const tag of tags) {
      expect(getGrammarTagLabel(tag)).not.toBe(tag);
    }
    expect(getGrammarTagLabel('shici_usage')).toBe('实词');
    expect(getGrammarTagLabel('unknown_tag')).toBe('unknown_tag');

    const volumes = [
      'g7a',
      'g7b',
      'g8a',
      'g8b',
      'g9a',
      'g9b',
      'hs_req1',
      'hs_req2',
      'hs_opt1',
      'hs_opt2',
      'hs_opt3',
    ];
    for (const vol of volumes) {
      expect(getTextbookFullLabel(vol)).not.toBe(vol);
      expect(getTextbookShortLabel(vol)).not.toBe(vol);
    }
    expect(getTextbookFullLabel('g7a')).toBe('七年级上册');
    expect(getTextbookShortLabel('hs_opt3')).toBe('选必下');
  });

  it('prioritizes CORS-safe EdgeOne CDN URL first and supports fallback across app-version endpoints', async () => {
    expect(ANDROID_VERSION_MANIFEST_URLS[0]).toBe(
      'https://sinodrill-cdn.mteacase.dpdns.org/releases/android/app-version.json'
    );

    const realRaw = await fs.readFile(ROOT_APP_VERSION_PATH, 'utf8');
    const expected = JSON.parse(realRaw) as {
      latest_version_name: string;
      latest_version_code: number;
      apk_url: string;
    };

    const calledUrls: string[] = [];
    const mockFetch: typeof fetch = async (input) => {
      const url = typeof input === 'string' ? input : input.toString();
      calledUrls.push(url);
      if (url.includes('sinodrill-cdn.mteacase.dpdns.org')) {
        // Simulate transient CDN 502 so secondary endpoint fallback is also exercised
        return new Response('<html><body>error</body></html>', { status: 502 });
      }
      return new Response(realRaw, {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      });
    };

    const manifest = await fetchLatestAndroidRelease({
      fetchImpl: mockFetch,
      timeoutMs: 2000,
    });

    expect(calledUrls).toEqual([
      'https://sinodrill-cdn.mteacase.dpdns.org/releases/android/app-version.json',
      'https://gitee.com/MTeaCase/SinoDrill/raw/main/app-version.json',
    ]);
    expect(manifest.latest_version_name).toBe(expected.latest_version_name);
    expect(manifest.latest_version_code).toBe(expected.latest_version_code);
    expect(manifest.apk_url).toBe(expected.apk_url);
    expect(manifest.release_page_url || ANDROID_RELEASE_PAGE_FALLBACK).toContain('releases');
  });
});
