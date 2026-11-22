import {City, Route, Run, TicketPrice} from '../components/trip-selector/trip-selector.models';

export const LOCAL_CITIES: City[] = [
  // main
  {id: 'OHR', name: 'Ohrid'},
  {id: 'KOS', name: 'Kosel'},
  {id: 'LIV', name: 'Livoishta'},
  {id: 'PES', name: 'Peshtani'},
  {id: 'VELG', name: 'Velgoshti'},

  // stops
  {id: 'OTP', name: 'Otpad'},
  {id: 'LESK', name: 'LESKkoec'},
  {id: 'VAP', name: 'Vapila'},
  {id: 'BIZ', name: 'Biljanini Izvori'},
  {id: 'RAC', name: 'Racha'},
  {id: 'STF', name: 'Sveti Stefan'},
  {id: 'GRA', name: 'Granit'},
  {id: 'MET', name: 'Metropol'},
  {id: 'LAG', name: 'Lagadin'},
  {id: 'ELE', name: 'Eleshec'},
];

const getPartialRoutes = (keys: string[]): Record<string, TicketPrice> => {
  return keys.reduce((acc, key) => {
    if (pricesByRoutes[key]) {
      acc[key] = pricesByRoutes[key];
    }
    return acc;
  }, {} as Record<string, TicketPrice>);
};

export const pricesByRoutes: Record<string, TicketPrice> = {
  'OHR-VELG': {oneWayTicketMKD: 40, returnTicketMKD: 60, monthlyTicketMKD: 1400},
  'OHR-OTP': {oneWayTicketMKD: 40, returnTicketMKD: 60},
  'OTP-OHR': {oneWayTicketMKD: 40, returnTicketMKD: 60},
  'VELG-OHR': {oneWayTicketMKD: 40, returnTicketMKD: 60, monthlyTicketMKD: 1400},

  'OHR-LESK': {oneWayTicketMKD: 50, returnTicketMKD: 60, monthlyTicketMKD: 1500},
  'LESK-OHR': {oneWayTicketMKD: 50, returnTicketMKD: 60, monthlyTicketMKD: 1500},
  'OHR-KOS': {oneWayTicketMKD: 60, returnTicketMKD: 80, monthlyTicketMKD: 1700},
  'KOS-OHR': {oneWayTicketMKD: 60, returnTicketMKD: 80, monthlyTicketMKD: 1700},
  'OHR-VAP': {oneWayTicketMKD: 70, returnTicketMKD: 100},
  'VAP-OHR': {oneWayTicketMKD: 70, returnTicketMKD: 100},
  'OHR-LIV': {oneWayTicketMKD: 70, returnTicketMKD: 100, monthlyTicketMKD: 1900},
  'LIV-OHR': {oneWayTicketMKD: 70, returnTicketMKD: 100, monthlyTicketMKD: 1900},
  'LESK-KOS': {oneWayTicketMKD: 50},
  'KOS-LESK': {oneWayTicketMKD: 50},
  'LESK-VAP': {oneWayTicketMKD: 50},
  'VAP-LESK': {oneWayTicketMKD: 50},
  'LESK-LIV': {oneWayTicketMKD: 50},
  'LIV-LESK': {oneWayTicketMKD: 50},
  'KOS-VAP': {oneWayTicketMKD: 50},
  'VAP-KOS': {oneWayTicketMKD: 50},
  'KOS-LIV': {oneWayTicketMKD: 50},
  'LIV-KOS': {oneWayTicketMKD: 50},
  'VAP-LIV': {oneWayTicketMKD: 50},
  'LIV-VAP': {oneWayTicketMKD: 50},

  'OHR-BIZ': {oneWayTicketMKD: 50},
  'BIZ-OHR': {oneWayTicketMKD: 50},
  'OHR-RAC': {oneWayTicketMKD: 50, monthlyTicketMKD: 1400},
  'RAC-OHR': {oneWayTicketMKD: 50, monthlyTicketMKD: 1400},
  'OHR-STF': {oneWayTicketMKD: 50, returnTicketMKD: 80, monthlyTicketMKD: 1400},
  'STF-OHR': {oneWayTicketMKD: 50, returnTicketMKD: 80, monthlyTicketMKD: 1400},
  'OHR-GRA': {oneWayTicketMKD: 60, monthlyTicketMKD: 1800},
  'GRA-OHR': {oneWayTicketMKD: 60, monthlyTicketMKD: 1800},
  'OHR-MET': {oneWayTicketMKD: 60, monthlyTicketMKD: 1800},
  'MET-OHR': {oneWayTicketMKD: 60, monthlyTicketMKD: 1800},
  'OHR-LAG': {oneWayTicketMKD: 60, monthlyTicketMKD: 2000},
  'LAG-OHR': {oneWayTicketMKD: 60, monthlyTicketMKD: 2000},
  'OHR-ELE': {oneWayTicketMKD: 60},
  'ELE-OHR': {oneWayTicketMKD: 60},
  'OHR-PES': {oneWayTicketMKD: 60, returnTicketMKD: 100, monthlyTicketMKD: 2000},
  'PES-OHR': {oneWayTicketMKD: 60, returnTicketMKD: 100, monthlyTicketMKD: 2000},
  'BIZ-RAC': {oneWayTicketMKD: 50},
  'RAC-BIZ': {oneWayTicketMKD: 50},
  'BIZ-STF': {oneWayTicketMKD: 50},
  'STF-BIZ': {oneWayTicketMKD: 50},
  'BIZ-GRA': {oneWayTicketMKD: 60},
  'GRA-BIZ': {oneWayTicketMKD: 60},
  'BIZ-MET': {oneWayTicketMKD: 60},
  'MET-BIZ': {oneWayTicketMKD: 60},
  'BIZ-LAG': {oneWayTicketMKD: 60},
  'LAG-BIZ': {oneWayTicketMKD: 60},
  'BIZ-ELE': {oneWayTicketMKD: 60},
  'ELE-BIZ': {oneWayTicketMKD: 60},
  'BIZ-PES': {oneWayTicketMKD: 60},
  'PES-BIZ': {oneWayTicketMKD: 60},
  'RAC-STF': {oneWayTicketMKD: 50},
  'STF-RAC': {oneWayTicketMKD: 50},
  'RAC-GRA': {oneWayTicketMKD: 50},
  'GRA-RAC': {oneWayTicketMKD: 50},
  'RAC-MET': {oneWayTicketMKD: 50},
  'MET-RAC': {oneWayTicketMKD: 50},
  'RAC-LAG': {oneWayTicketMKD: 50},
  'LAG-RAC': {oneWayTicketMKD: 50},
  'RAC-ELE': {oneWayTicketMKD: 50},
  'ELE-RAC': {oneWayTicketMKD: 50},
  'RAC-PES': {oneWayTicketMKD: 60, monthlyTicketMKD: 1400},
  'PES-RAC': {oneWayTicketMKD: 60, monthlyTicketMKD: 1400},
  'STF-GRA': {oneWayTicketMKD: 50},
  'GRA-STF': {oneWayTicketMKD: 50},
  'STF-MET': {oneWayTicketMKD: 50},
  'MET-STF': {oneWayTicketMKD: 50},
  'STF-LAG': {oneWayTicketMKD: 50},
  'LAG-STF': {oneWayTicketMKD: 50},
  'STF-ELE': {oneWayTicketMKD: 50},
  'ELE-STF': {oneWayTicketMKD: 50},
  'STF-PES': {oneWayTicketMKD: 60},
  'PES-STF': {oneWayTicketMKD: 60},
  'GRA-MET': {oneWayTicketMKD: 50},
  'MET-GRA': {oneWayTicketMKD: 50},
  'GRA-LAG': {oneWayTicketMKD: 50},
  'LAG-GRA': {oneWayTicketMKD: 50},
  'GRA-ELE': {oneWayTicketMKD: 50},
  'ELE-GRA': {oneWayTicketMKD: 50},
  'GRA-PES': {oneWayTicketMKD: 50},
  'PES-GRA': {oneWayTicketMKD: 50},
  'MET-LAG': {oneWayTicketMKD: 50},
  'LAG-MET': {oneWayTicketMKD: 50},
  'MET-ELE': {oneWayTicketMKD: 50},
  'ELE-MET': {oneWayTicketMKD: 50},
  'MET-PES': {oneWayTicketMKD: 50, monthlyTicketMKD: 1400},
  'PES-MET': {oneWayTicketMKD: 50, monthlyTicketMKD: 1400},
  'LAG-ELE': {oneWayTicketMKD: 50},
  'ELE-LAG': {oneWayTicketMKD: 50},
  'LAG-PES': {oneWayTicketMKD: 50},
  'PES-LAG': {oneWayTicketMKD: 50},
  'ELE-PES': {oneWayTicketMKD: 50},
  'PES-ELE': {oneWayTicketMKD: 50},
};

export const LOCAL_RUNS: Run[] = [
  {id: 'R1-0515', routeId: 'R1', departureTimeLocal: '05:15'},
  {id: 'R1-0615', routeId: 'R1', departureTimeLocal: '06:15'},
  {id: 'R1-0645', routeId: 'R1', departureTimeLocal: '06:45'},
  {id: 'R1-0715', routeId: 'R1', departureTimeLocal: '07:15'},
  {id: 'R1-0815', routeId: 'R1', departureTimeLocal: '08:15'},
  {id: 'R1-1000', routeId: 'R1', departureTimeLocal: '10:00'},
  {id: 'R1-1245', routeId: 'R1', departureTimeLocal: '12:45'},
  {id: 'R1-1320', routeId: 'R1', departureTimeLocal: '13:20'},
  {id: 'R1-1415', routeId: 'R1', departureTimeLocal: '14:15'},
  {id: 'R1-1515', routeId: 'R1', departureTimeLocal: '15:15'},
  {id: 'R1-1530', routeId: 'R1', departureTimeLocal: '16:30'},
  {id: 'R1-1930', routeId: 'R1', departureTimeLocal: '19:30'},
  {id: 'R1-2030', routeId: 'R1', departureTimeLocal: '20:30'},
  {id: 'R1-2130', routeId: 'R1', departureTimeLocal: '21:30'},
  {id: 'R1-2215', routeId: 'R1', departureTimeLocal: '22:15'},

  {id: 'R2-0530', routeId: 'R2', departureTimeLocal: '05:30'},
  {id: 'R2-0630', routeId: 'R2', departureTimeLocal: '06:30'},
  {id: 'R2-0700', routeId: 'R2', departureTimeLocal: '07:00'},
  {id: 'R2-0730', routeId: 'R2', departureTimeLocal: '07:30'},
  {id: 'R2-0830', routeId: 'R2', departureTimeLocal: '08:30'},
  {id: 'R2-1015', routeId: 'R2', departureTimeLocal: '10:15'},
  {id: 'R2-1300', routeId: 'R2', departureTimeLocal: '13:00'},
  {id: 'R2-1335', routeId: 'R2', departureTimeLocal: '13:35'},
  {id: 'R2-1430', routeId: 'R2', departureTimeLocal: '14:30'},
  {id: 'R2-1515', routeId: 'R2', departureTimeLocal: '15:15'},
  {id: 'R2-1645', routeId: 'R2', departureTimeLocal: '16:45'},
  {id: 'R2-1945', routeId: 'R2', departureTimeLocal: '19:45'},
  {id: 'R2-2045', routeId: 'R2', departureTimeLocal: '20:45'},
  {id: 'R2-2145', routeId: 'R2', departureTimeLocal: '21:45'},
  {id: 'R2-2230', routeId: 'R2', departureTimeLocal: '22:30'},

  {id: 'R3-0500', routeId: 'R3', departureTimeLocal: '05:00'},
  {id: 'R3-0800', routeId: 'R3', departureTimeLocal: '08:00'},
  {id: 'R3-1000', routeId: 'R3', departureTimeLocal: '10:00'},
  {id: 'R3-1430', routeId: 'R3', departureTimeLocal: '14:30'},
  {id: 'R3-2115', routeId: 'R3', departureTimeLocal: '21:15'},

  {id: 'R4-0520', routeId: 'R4', departureTimeLocal: '05:20'},
  {id: 'R4-0820', routeId: 'R4', departureTimeLocal: '08:20'},
  {id: 'R4-1020', routeId: 'R4', departureTimeLocal: '10:20'},
  {id: 'R4-1450', routeId: 'R4', departureTimeLocal: '14:50'},
  {id: 'R4-2135', routeId: 'R4', departureTimeLocal: '21:35'},

  {id: 'R5-0540', routeId: 'R5', departureTimeLocal: '05:40'},
  {id: 'R5-0640', routeId: 'R5', departureTimeLocal: '06:40'},
  {id: 'R5-1220', routeId: 'R5', departureTimeLocal: '12:20'},
  {id: 'R5-1330', routeId: 'R5', departureTimeLocal: '13:30'},
  {id: 'R5-1515', routeId: 'R5', departureTimeLocal: '15:15'},
  {id: 'R5-1615', routeId: 'R5', departureTimeLocal: '16:15'},
  {id: 'R5-2215', routeId: 'R5', departureTimeLocal: '22:15'},

  {id: 'R6-0610', routeId: 'R6', departureTimeLocal: '06:10'},
  {id: 'R6-0710', routeId: 'R6', departureTimeLocal: '07:10'},
  {id: 'R6-1250', routeId: 'R6', departureTimeLocal: '12:50'},
  {id: 'R6-1400', routeId: 'R6', departureTimeLocal: '14:00'},
  {id: 'R6-1545', routeId: 'R6', departureTimeLocal: '15:45'},
  {id: 'R6-1645', routeId: 'R6', departureTimeLocal: '16:45'},
  {id: 'R6-2000', routeId: 'R6', departureTimeLocal: '20:00'},
  {id: 'R6-2245', routeId: 'R6', departureTimeLocal: '22:45'},

  {id: 'R7-0445', routeId: 'R7', departureTimeLocal: '04:45'},
  {id: 'R7-0520', routeId: 'R7', departureTimeLocal: '05:20'},
  {id: 'R7-0620', routeId: 'R7', departureTimeLocal: '06:20'},
  {id: 'R7-0720', routeId: 'R7', departureTimeLocal: '07:20'},
  {id: 'R7-1000', routeId: 'R7', departureTimeLocal: '10:00'},
  {id: 'R7-1215', routeId: 'R7', departureTimeLocal: '12:15'},
  {id: 'R7-1320', routeId: 'R7', departureTimeLocal: '13:20'},
  {id: 'R7-1430', routeId: 'R7', departureTimeLocal: '14:30'},
  {id: 'R7-1520', routeId: 'R7', departureTimeLocal: '15:20'},
  {id: 'R7-1630', routeId: 'R7', departureTimeLocal: '16:30'},
  {id: 'R7-1920', routeId: 'R7', departureTimeLocal: '19:20'},
  {id: 'R7-2130', routeId: 'R7', departureTimeLocal: '21:30'},
  {id: 'R7-2230', routeId: 'R7', departureTimeLocal: '22:30'},

  {id: 'R8-0505', routeId: 'R8', departureTimeLocal: '05:05'},
  {id: 'R8-0555', routeId: 'R8', departureTimeLocal: '05:55'},
  {id: 'R8-0655', routeId: 'R8', departureTimeLocal: '06:55'},
  {id: 'R8-0815', routeId: 'R8', departureTimeLocal: '08:15'},
  {id: 'R8-1020', routeId: 'R8', departureTimeLocal: '10:20'},
  {id: 'R8-1245', routeId: 'R8', departureTimeLocal: '12:45'},
  {id: 'R8-1345', routeId: 'R8', departureTimeLocal: '13:45'},
  {id: 'R8-1450', routeId: 'R8', departureTimeLocal: '14:50'},
  {id: 'R8-1540', routeId: 'R8', departureTimeLocal: '15:40'},
  {id: 'R8-1655', routeId: 'R8', departureTimeLocal: '16:55'},
  {id: 'R8-1940', routeId: 'R8', departureTimeLocal: '19:40'},
  {id: 'R8-2150', routeId: 'R8', departureTimeLocal: '21:50'},
  {id: 'R8-2250', routeId: 'R8', departureTimeLocal: '22:50'},
];

export const LOCAL_ROUTES: Route[] = [
  {
    id: 'R1',
    name: 'OHR-VELG',
    prices: getPartialRoutes(['OHR-OTP', 'OHR-VELG']),
    stops: [
      {
        cityId: 'OHR',
        arrivalOffsetMin: 0,
        departureOffsetMin: 0,
        boardingLocations: [
          {
            lat: 41.1161653, lng: 20.8037175, label: {
              mk: 'Пекара Мартина',
              en: 'Bakery Martina',
              sr: 'Пекара Мартина',
            }
          },
          {
            lat: 41.113135, lng: 20.807879, label: {
              mk: 'Гимназиjа „Свети Климент Охридски”',
              en: 'Gymnasium "Saint Clement of Ohrid"',
              sr: 'Гимназиjе „Свети Климент Охридски”',
            }
          },
          {
            lat: 41.116269, lng: 20.813812, label: {
              mk: 'Месара Џорго',
              en: 'Butcher shop Dzorgo',
              sr: 'Месара Џорго',
            }
          },
          {
            lat: 41.12011, lng: 20.8133158, label: {
              mk: 'ООУ „Христо Узунов”',
              en: 'Elementary School "Hristo Uzunov"',
              sr: 'ООУ „Христо Узунов”',
            }
          },
          {
            lat: 41.1235234, lng: 20.8127321, label: {
              mk: 'Наспроти АД Галеб',
              en: 'Across AD Galeb',
              sr: 'Супротно АД Галеб',
            }
          },
          {
            lat: 41.1244224, lng: 20.8136612, label: {
              mk: 'Лукоил',
              en: 'Lukoil',
              sr: 'Лукоил',
            }
          },
        ]
      },
      {cityId: 'OTP', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'VELG', arrivalOffsetMin: 15, departureOffsetMin: 15}
    ]
  },
  {
    id: 'R2',
    name: 'VELG-OHR',
    prices: getPartialRoutes(['OTP-OHR', 'VELG-OHR']),
    stops: [
      {cityId: 'VELG', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'OTP', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'OHR', arrivalOffsetMin: 15, departureOffsetMin: 15}
    ]
  },
  {
    id: 'R3',
    name: 'OHR-KOS',
    prices: getPartialRoutes(['OHR-LESK', 'OHR-KOS', 'LESK-KOS']),
    stops: [
      {
        cityId: 'OHR', arrivalOffsetMin: 0, departureOffsetMin: 0,
        boardingLocations: [
          {
            lat: 41.1161653, lng: 20.8037175, label: {
              mk: 'Пекара Мартина',
              en: 'Bakery Martina',
              sr: 'Пекара Мартина',
            }
          },
          {
            lat: 41.113135, lng: 20.807879, label: {
              mk: 'Гимназиjа „Свети Климент Охридски”',
              en: 'Gymnasium "Saint Clement of Ohrid"',
              sr: 'Гимназиjе „Свети Климент Охридски”',
            }
          },
          {
            lat: 41.116269, lng: 20.813812, label: {
              mk: 'Месара Џорго',
              en: 'Butcher shop Dzorgo',
              sr: 'Месара Џорго',
            }
          },
          {
            lat: 41.1235234, lng: 20.8127321, label: {
              mk: 'Наспроти АД Галеб',
              en: 'Across AD Galeb',
              sr: 'Супротно АД Галеб',
            }
          },
        ]
      },
      {cityId: 'LESK', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'KOS', arrivalOffsetMin: 20, departureOffsetMin: 20},
    ],
  },
  {
    id: 'R4',
    name: 'KOS-OHR',
    prices: getPartialRoutes(['KOS-LESK', 'KOS-OHR', 'LESK-OHR']),
    stops: [
      {cityId: 'KOS', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'LESK', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'OHR', arrivalOffsetMin: 20, departureOffsetMin: 20},
    ],
  },
  {
    id: 'R5',
    name: 'OHR-LIV',
    prices: getPartialRoutes(['OHR-LESK', 'OHR-KOS', 'OHR-VAP', 'OHR-LIV',
      'LESK-KOS', 'LESK-VAP', 'LESK-LIV',
      'KOS-VAP', 'KOS-LIV', 'VAP-LIV']),
    stops: [
      {
        cityId: 'OHR', arrivalOffsetMin: 0, departureOffsetMin: 0,
        boardingLocations: [
          {
            lat: 41.1161653, lng: 20.8037175, label: {
              mk: 'Пекара Мартина',
              en: 'Bakery Martina',
              sr: 'Пекара Мартина',
            }
          },
          {
            lat: 41.113135, lng: 20.807879, label: {
              mk: 'Гимназиjа „Свети Климент Охридски”',
              en: 'Gymnasium "Saint Clement of Ohrid"',
              sr: 'Гимназиjе „Свети Климент Охридски”',
            }
          },
          {
            lat: 41.116269, lng: 20.813812, label: {
              mk: 'Месара Џорго',
              en: 'Butcher shop Dzorgo',
              sr: 'Месара Џорго',
            }
          },
          {
            lat: 41.1235234, lng: 20.8127321, label: {
              mk: 'Наспроти АД Галеб',
              en: 'Across AD Galeb',
              sr: 'Супротно АД Галеб',
            }
          },
        ]
      },
      {cityId: 'LESK', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'KOS', arrivalOffsetMin: 20, departureOffsetMin: 20},
      {cityId: 'VAP', arrivalOffsetMin: 20, departureOffsetMin: 20},
      {cityId: 'LIV', arrivalOffsetMin: 30, departureOffsetMin: 30},
    ],
  },
  {
    id: 'R6',
    name: 'LIV-OHR',
    prices: getPartialRoutes(['LIV-VAP', 'LIV-KOS', 'LIV-LESK', 'LIV-OHR',
      'VAP-KOS', 'VAP-LESK', 'VAP-OHR',
      'KOS-LESK', 'KOS-OHR', 'LESK-OHR']),
    stops: [
      {cityId: 'LIV', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'VAP', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'KOS', arrivalOffsetMin: 20, departureOffsetMin: 20},
      {cityId: 'LESK', arrivalOffsetMin: 20, departureOffsetMin: 20},
      {cityId: 'OHR', arrivalOffsetMin: 30, departureOffsetMin: 30},
    ],
  },
  {
    id: 'R7',
    name: 'OHR-PES',
    prices: getPartialRoutes([
      'OHR-BIZ', 'OHR-RAC', 'OHR-STF', 'OHR-GRA', 'OHR-MET', 'OHR-LAG', 'OHR-ELE', 'OHR-PES',
      'BIZ-RAC', 'BIZ-STF', 'BIZ-GRA', 'BIZ-MET', 'BIZ-LAG', 'BIZ-ELE', 'BIZ-PES',
      'RAC-STF', 'RAC-GRA', 'RAC-MET', 'RAC-LAG', 'RAC-ELE', 'RAC-PES',
      'STF-GRA', 'STF-MET', 'STF-LAG', 'STF-ELE', 'STF-PES',
      'GRA-MET', 'GRA-LAG', 'GRA-ELE', 'GRA-PES',
      'MET-LAG', 'MET-ELE', 'MET-PES',
      'LAG-ELE', 'LAG-PES',
      'ELE-PES'
    ]),
    stops: [
      {
        cityId: 'OHR', arrivalOffsetMin: 0, departureOffsetMin: 0,
        boardingLocations: [
          {
            lat: 41.1161653, lng: 20.8037175, label: {
              mk: 'Пекара Мартина',
              en: 'Bakery Martina',
              sr: 'Пекара Мартина',
            }
          },
          {
            lat: 41.113135, lng: 20.807879, label: {
              mk: 'Гимназиjа „Свети Климент Охридски”',
              en: 'Gymnasium "Saint Clement of Ohrid"',
              sr: 'Гимназиjе „Свети Климент Охридски”',
            }
          },
          {
            lat: 41.111739, lng: 20.808876, label: {
              mk: 'Градска пекара',
              en: 'City bakery',
              sr: 'Градска пекара',
            }
          },
          {
            lat: 41.1071577, lng: 20.8134505, label: {
              mk: 'Билјанини извори',
              en: 'Biljanini Izvori',
              sr: 'Биљанини извори',
            }
          }
        ]
      },
      {cityId: 'BIZ', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'RAC', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'STF', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'GRA', arrivalOffsetMin: 10, departureOffsetMin: 0},
      {cityId: 'MET', arrivalOffsetMin: 10, departureOffsetMin: 0},
      {cityId: 'LAG', arrivalOffsetMin: 10, departureOffsetMin: 0},
      {cityId: 'ELE', arrivalOffsetMin: 10, departureOffsetMin: 0},
      {cityId: 'PES', arrivalOffsetMin: 20, departureOffsetMin: 20},
    ],
  },
  {
    id: 'R8',
    name: 'PES-OHR',
    prices: getPartialRoutes([
      'PES-ELE', 'PES-LAG', 'PES-MET', 'PES-GRA', 'PES-STF', 'PES-RAC', 'PES-BIZ', 'PES-OHR',
      'ELE-LAG', 'ELE-MET', 'ELE-GRA', 'ELE-STF', 'ELE-RAC', 'ELE-BIZ', 'ELE-OHR',
      'LAG-MET', 'LAG-GRA', 'LAG-STF', 'LAG-RAC', 'LAG-BIZ', 'LAG-OHR',
      'MET-GRA', 'MET-STF', 'MET-RAC', 'MET-BIZ', 'MET-OHR',
      'GRA-STF', 'GRA-RAC', 'GRA-BIZ', 'GRA-OHR',
      'STF-RAC', 'STF-BIZ', 'STF-OHR',
      'RAC-BIZ', 'RAC-OHR',
      'BIZ-OHR'
    ]),
    stops: [
      {cityId: 'PES', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'ELE', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'LAG', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'MET', arrivalOffsetMin: 0, departureOffsetMin: 0},
      {cityId: 'GRA', arrivalOffsetMin: 10, departureOffsetMin: 0},
      {cityId: 'STF', arrivalOffsetMin: 10, departureOffsetMin: 0},
      {cityId: 'RAC', arrivalOffsetMin: 10, departureOffsetMin: 0},
      {cityId: 'BIZ', arrivalOffsetMin: 10, departureOffsetMin: 0},
      {cityId: 'OHR', arrivalOffsetMin: 20, departureOffsetMin: 20},
    ],
  }
];
