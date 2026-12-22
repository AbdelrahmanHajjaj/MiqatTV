// The five prayers of the captured day (Cairo, 22 December 2026). `index` is the shared core prayer index.
export const DAY = [
  { id: 'fajr', index: 0, en: 'Fajr', ar: 'الفجر', time: '5:14', half: 'am' },
  { id: 'dhuhr', index: 2, en: 'Dhuhr', ar: 'الظهر', time: '11:54', half: 'am' },
  { id: 'asr', index: 3, en: 'Asr', ar: 'العصر', time: '2:41', half: 'pm' },
  { id: 'maghrib', index: 4, en: 'Maghrib', ar: 'المغرب', time: '4:59', half: 'pm' },
  { id: 'isha', index: 5, en: 'Isha', ar: 'العشاء', time: '6:23', half: 'pm' },
] as const;

export const dayTime = (time: string, half: 'am' | 'pm', ar: boolean) => ar
  ? time.replace(/\d/g, digit => '٠١٢٣٤٥٦٧٨٩'[Number(digit)]) + (half === 'am' ? ' ص' : ' م')
  : time + (half === 'am' ? ' AM' : ' PM');
