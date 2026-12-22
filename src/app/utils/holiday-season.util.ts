/**
 * The Christmas and New Year holidays as Macedonia celebrates them: from 1 December
 * through Orthodox Christmas (7 January) to Old New Year on 14 January, in the visitor's
 * own time zone.
 */
export function isHolidaySeason(date: Date): boolean {
  const month = date.getMonth();
  return month === 11 || (month === 0 && date.getDate() <= 14);
}
