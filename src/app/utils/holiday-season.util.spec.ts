import { isHolidaySeason } from './holiday-season.util';

describe('isHolidaySeason', () => {
  it.each([
    ['30 November', new Date(2026, 10, 30), false],
    ['1 December', new Date(2026, 11, 1), true],
    ['31 December', new Date(2026, 11, 31, 23, 59), true],
    ['1 January', new Date(2027, 0, 1), true],
    ['Orthodox Christmas, 7 January', new Date(2027, 0, 7), true],
    ['Old New Year, 14 January', new Date(2027, 0, 14, 23, 59), true],
    ['15 January', new Date(2027, 0, 15), false],
    ['July', new Date(2027, 6, 1), false],
  ])('%s → %s', (_day, date, expected) => {
    expect(isHolidaySeason(date)).toBe(expected);
  });
});
