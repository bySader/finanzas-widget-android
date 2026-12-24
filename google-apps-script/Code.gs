/**
 * Finanzas Personales — Backend API + Mini Web App Móvil (PWA)
 * Diseñado específicamente para la estructura de "Registro de Movimientos":
 *  - Liquidez:             B3:D9  (Nomina, Efectivo, Cetes, GBM, Vales Despensa, Total)
 *  - Registro de Ingresos: B12:E30 (Concepto, Monto, Destino, Fecha)
 *  - Movimientos (Gastos): G3:K57  (Fecha, Categoria, Descripcion, Monto, Metodo Pago + fila Total =)
 *  - Presupuesto Mensual:  M3:P14  (Concepto, V. Inicial, V. Actual, V. Restante + fila Total =)
 *
 * INSTRUCCIONES DE INSTALACIÓN (2 minutos):
 *  1. Abre tu Google Sheet "Registro de Movimientos".
 *  2. Menú Extensiones -> Apps Script.
 *  3. Borra el contenido de Código.gs y pega todo este archivo.
 *  4. (Opcional) Cambia API_TOKEN abajo por un PIN o clave personal.
 *  5. Haz clic en "Implementar" -> "Nueva implementación" -> Tipo: "Aplicación web".
 *     - Ejecutar como: "Yo"
 *     - Quién tiene acceso: "Cualquier persona" (necesario para que el widget de Android lea JSON sin pantalla OAuth)
 *  6. Copia la URL de la aplicación web (/exec) y pégala en la app "Finanzas Widget" en tu Android.
 */

const API_TOKEN = ''; // Opcional: escribe aquí un PIN secreto (ej. 'miClave2026') y pon el mismo en la app Android.
const TEMPLATE_SHEET_NAME = 'Datos';
const CETES_ANNUAL_RATE = 0.06; // 6.0% anual
const GBM_ANNUAL_RATE = 0.035;  // 3.5% anual

const SPANISH_MONTHS = [
  'Enero', 'Febrero', 'Marzo', 'Abril', 'Mayo', 'Junio',
  'Julio', 'Agosto', 'Septiembre', 'Octubre', 'Noviembre', 'Diciembre'
];

const DEFAULT_CATEGORIES = [
  'Hijas', 'Servicios', 'Comida', 'Gasolina', 'Entretenimiento',
  'Auto', 'Salud', 'Ropa', 'Tarjetas de Credito', 'Inversión', 'Ajuste', 'Traspaso'
];

const DEFAULT_PAYMENT_METHODS = [
  'Nomina', 'Efectivo', 'TC Banorte Clasic', 'TC Amex',
  'Vales Despensa', 'TC Banorte Gold', 'Liverpool TC'
];

const DEFAULT_INCOME_DESTINATIONS = [
  'Nomina', 'Efectivo', 'Cetes', 'GBM', 'Vales Despensa'
];

function doGet(e) {
  const params = (e && e.parameter) ? e.parameter : {};
  if (!params.action) {
    return HtmlService.createHtmlOutput(buildMobileWebAppHtml_())
      .setTitle('Mis Finanzas · Registro de Movimientos')
      .addMetaTag('viewport', 'width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no');
  }
  return jsonResponse_(handleAction_(params));
}

function doPost(e) {
  let payload = {};
  if (e && e.parameter) {
    for (const k in e.parameter) {
      payload[k] = e.parameter[k];
    }
  }
  if (e && e.postData && e.postData.contents) {
    try {
      const parsed = JSON.parse(e.postData.contents);
      for (const k in parsed) {
        payload[k] = parsed[k];
      }
    } catch (err) {
      return jsonResponse_({ ok: false, error: 'JSON inválido en POST: ' + err.message });
    }
  }
  return jsonResponse_(handleAction_(payload));
}

/** Llamada directa para google.script.run desde la mini web app integrada */
function runClientAction(payload) {
  return handleAction_(payload || {});
}

function handleAction_(payload) {
  try {
    if (API_TOKEN && String(payload.token || '') !== API_TOKEN) {
      return { ok: false, error: 'Token o PIN inválido. Verifica la configuración en la app.' };
    }

    const action = String(payload.action || 'summary');
    const ss = SpreadsheetApp.getActiveSpreadsheet();

    if (action === 'summary') {
      return buildSummary_(ss, payload.sheet);
    }
    if (action === 'addExpense') {
      return addExpense_(ss, payload);
    }
    if (action === 'addIncome') {
      return addIncome_(ss, payload);
    }
    if (action === 'createMonth') {
      return createCurrentMonthSheet_(ss, payload.monthName);
    }
    if (action === 'updateInvestment') {
      return updateInvestmentBalance_(ss, payload);
    }
    if (action === 'creditPayment') {
      return payCreditCard_(ss, payload);
    }

    return { ok: false, error: 'Acción no reconocida: ' + action };
  } catch (err) {
    return { ok: false, error: err && err.message ? err.message : String(err) };
  }
}

function jsonResponse_(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}

/**
 * Detecta todas las pestañas que tienen el formato mensual (B2 = "Liquidez").
 * Ordena poniendo el mes actual primero (si existe), luego meses cronológicos descendentes y "Datos".
 */
function listMonthlySheets_(ss) {
  const allSheets = ss.getSheets();
  const candidates = [];

  for (let i = 0; i < allSheets.length; i++) {
    const sh = allSheets[i];
    const name = sh.getName();
    // Lectura rápida de B2:M2 para confirmar que es una pestaña de movimientos mensuales
    const topRow = sh.getRange(2, 2, 1, 12).getDisplayValues()[0];
    const b2 = String(topRow[0] || '').trim().toLowerCase();
    const m2 = String(topRow[11] || '').trim().toLowerCase();
    if (b2 === 'liquidez' || m2.indexOf('presupuesto') !== -1) {
      candidates.push({
        name: name,
        sortScore: monthNameScore_(name)
      });
    }
  }

  candidates.sort(function(a, b) {
    return b.sortScore - a.sortScore;
  });

  return candidates.map(function(c) { return c.name; });
}

function monthNameScore_(name) {
  const trimmed = String(name || '').trim();
  if (trimmed === currentSpanishMonthName_()) {
    return 9999999;
  }
  const parts = trimmed.split(/\s+/);
  if (parts.length >= 2) {
    const mIdx = SPANISH_MONTHS.findIndex(function(m) {
      return m.toLowerCase() === parts[0].toLowerCase();
    });
    const year = parseInt(parts[1], 10);
    if (mIdx !== -1 && !isNaN(year)) {
      return year * 100 + (mIdx + 1);
    }
  }
  if (trimmed.toLowerCase() === TEMPLATE_SHEET_NAME.toLowerCase()) {
    return 100000; // Si aún no existe la hoja del mes actual, "Datos" o el último mes quedan arriba
  }
  return 0;
}

function currentSpanishMonthName_() {
  const now = new Date();
  return SPANISH_MONTHS[now.getMonth()] + ' ' + now.getFullYear();
}

function resolveTargetSheet_(ss, requestedName, monthlyNames) {
  if (requestedName && requestedName !== 'auto') {
    const exact = ss.getSheetByName(requestedName);
    if (exact) return exact;
  }
  const currentMonth = currentSpanishMonthName_();
  const currentSh = ss.getSheetByName(currentMonth);
  if (currentSh) return currentSh;

  // Preferir el mes cronológico más reciente con movimientos; si no, Datos
  for (let i = 0; i < monthlyNames.length; i++) {
    if (monthlyNames[i] !== TEMPLATE_SHEET_NAME) {
      return ss.getSheetByName(monthlyNames[i]);
    }
  }
  if (monthlyNames.length > 0) {
    return ss.getSheetByName(monthlyNames[0]);
  }
  return ss.getSheets()[0];
}

function buildSummary_(ss, requestedSheetName) {
  const monthlySheets = listMonthlySheets_(ss);
  const sheet = resolveTargetSheet_(ss, requestedSheetName, monthlySheets);
  const sheetName = sheet.getName();
  const lastRow = Math.max(sheet.getLastRow(), 58);
  const maxCols = 16; // A..P

  const values = sheet.getRange(1, 1, lastRow, maxCols).getValues();
  const display = sheet.getRange(1, 1, lastRow, maxCols).getDisplayValues();
  const tz = ss.getSpreadsheetTimeZone() || Session.getScriptTimeZone() || 'America/Mexico_City';

  // 1. Liquidez (B4:D8 y Total en C9)
  const liquidezItems = [];
  let liquidezTotal = 0;
  for (let r = 3; r <= 9; r++) { // 0-indexed: row 4 is index 3
    if (r >= values.length) break;
    const label = String(display[r][1] || '').trim();
    const amount = toNumber_(values[r][2]);
    const dateStr = formatCellDate_(values[r][3], display[r][3], tz);
    if (!label) continue;
    if (label.toLowerCase().indexOf('total') !== -1) {
      liquidezTotal = amount;
      break;
    }
    liquidezItems.push({
      nombre: label,
      monto: round2_(amount),
      fecha: dateStr
    });
  }
  if (!liquidezTotal && liquidezItems.length > 0) {
    liquidezTotal = liquidezItems.reduce(function(acc, it) { return acc + it.monto; }, 0);
  }

  // 2. Presupuesto Mensual (M4:P13 y Total en M14:P14)
  const presupuestoItems = [];
  let presInicialTotal = 0;
  let presActualTotal = 0;
  let presRestanteTotal = 0;
  const categoriesFromSheet = [];

  for (let r = 3; r <= 15; r++) {
    if (r >= values.length) break;
    const concepto = String(display[r][12] || '').trim(); // Col M = idx 12
    if (!concepto) continue;
    const inicial = round2_(toNumber_(values[r][13]));    // Col N = idx 13
    const actual = round2_(toNumber_(values[r][14]));     // Col O = idx 14
    const restante = round2_(toNumber_(values[r][15]));   // Col P = idx 15

    if (concepto.toLowerCase().indexOf('total') !== -1) {
      presInicialTotal = inicial;
      presActualTotal = actual;
      presRestanteTotal = restante;
      break;
    }

    categoriesFromSheet.push(concepto);
    const isExcludedFromOperating = (
      concepto.toLowerCase().indexOf('tarjeta') !== -1 ||
      concepto.toLowerCase().indexOf('inversi') !== -1
    );
    const pct = inicial > 0 ? Math.round((actual / inicial) * 1000) / 10 : (actual > 0 ? 100 : 0);
    let status = 'ok';
    if ((inicial > 0 && actual > inicial) || (!isExcludedFromOperating && restante < 0)) {
      status = 'exceeded';
    } else if (inicial > 0 && pct >= 80) {
      status = 'warning';
    }

    presupuestoItems.push({
      concepto: concepto,
      inicial: inicial,
      actual: actual,
      restante: restante,
      pct: pct,
      status: status,
      operativo: !isExcludedFromOperating
    });
  }

  const alerts = presupuestoItems
    .filter(function(item) { return item.operativo && (item.status === 'exceeded' || item.status === 'warning'); })
    .sort(function(a, b) {
      if (a.status !== b.status) return a.status === 'exceeded' ? -1 : 1;
      return a.restante - b.restante;
    });

  // 3. Movimientos de Gasto (G4:K hasta antes de "Total =")
  const totalExpenseRowIdx = findExpenseTotalRowIndex_(display);
  const movimientos = [];
  const paymentMethodsSet = {};
  DEFAULT_PAYMENT_METHODS.forEach(function(m) { paymentMethodsSet[m] = true; });

  for (let r = 3; r < totalExpenseRowIdx; r++) {
    if (r >= values.length) break;
    const rawFecha = values[r][6];       // Col G = idx 6
    const dispFecha = display[r][6];
    const categoria = String(display[r][7] || '').trim();   // Col H = idx 7
    const descripcion = String(display[r][8] || '').trim(); // Col I = idx 8
    const monto = round2_(toNumber_(values[r][9]));         // Col J = idx 9
    const metodoPago = String(display[r][10] || '').trim(); // Col K = idx 10

    if (!categoria && !descripcion && monto === 0) continue;
    if (metodoPago) paymentMethodsSet[metodoPago] = true;

    movimientos.push({
      id: 'G-' + (r + 1),
      fila: r + 1,
      tipo: 'gasto',
      fecha: formatCellDate_(rawFecha, dispFecha, tz),
      fechaIso: toIsoDate_(rawFecha, dispFecha, tz),
      categoria: categoria || 'Sin categoría',
      descripcion: descripcion || categoria || 'Gasto',
      monto: monto,
      metodoPago: metodoPago || 'Otro'
    });
  }

  // 4. Registro de Ingresos (B13:E30+)
  const maxIncomeRowIdx = Math.min(values.length, findIncomeLimitRowIndex_(display));
  let ingresosTotal = 0;
  for (let r = 12; r < maxIncomeRowIdx; r++) { // Row 13 = idx 12
    const concepto = String(display[r][1] || '').trim(); // Col B = idx 1
    const monto = round2_(toNumber_(values[r][2]));      // Col C = idx 2
    const destino = String(display[r][3] || '').trim();  // Col D = idx 3
    const rawFecha = values[r][4];                       // Col E = idx 4
    const dispFecha = display[r][4];

    if (!concepto && monto === 0) continue;
    ingresosTotal += monto;

    movimientos.push({
      id: 'I-' + (r + 1),
      fila: r + 1,
      tipo: 'ingreso',
      fecha: formatCellDate_(rawFecha, dispFecha, tz),
      fechaIso: toIsoDate_(rawFecha, dispFecha, tz),
      categoria: 'Ingreso',
      descripcion: concepto || ('Ingreso a ' + (destino || 'cuenta')),
      monto: monto,
      metodoPago: destino || 'Nomina'
    });
  }

  // Ordenar movimientos: más recientes primero (por fecha ISO y luego fila descendente)
  movimientos.sort(function(a, b) {
    if (a.fechaIso && b.fechaIso && a.fechaIso !== b.fechaIso) {
      return b.fechaIso.localeCompare(a.fechaIso);
    }
    return b.fila - a.fila;
  });

  // Unir categorías de la hoja + extras (Ajuste, Traspaso)
  const categoryList = categoriesFromSheet.slice();
  DEFAULT_CATEGORIES.forEach(function(cat) {
    if (categoryList.indexOf(cat) === -1) categoryList.push(cat);
  });

  const currentMonthSuggestion = currentSpanishMonthName_();
  const hasCurrentMonthSheet = monthlySheets.indexOf(currentMonthSuggestion) !== -1;

  const creditosData = buildCreditos_(ss);
  const inversionesData = buildInversiones_(liquidezItems, tz);

  return {
    ok: true,
    creditEngineVersion: 2,
    spreadsheetTitle: ss.getName(),
    activeSheet: sheetName,
    sheets: monthlySheets,
    suggestedCurrentMonth: currentMonthSuggestion,
    hasCurrentMonthSheet: hasCurrentMonthSheet,
    updatedAt: Utilities.formatDate(new Date(), tz, 'dd/MM/yyyy HH:mm'),
    liquidez: {
      total: round2_(liquidezTotal),
      cuentas: liquidezItems
    },
    presupuesto: {
      inicial: presInicialTotal,
      actual: presActualTotal,
      restante: presRestanteTotal,
      pct: presInicialTotal > 0 ? Math.round((presActualTotal / presInicialTotal) * 1000) / 10 : 0,
      categorias: presupuestoItems,
      alertas: alerts
    },
    creditos: creditosData,
    inversiones: inversionesData,
    ingresosMes: round2_(ingresosTotal),
    movimientos: movimientos,
    catalogos: {
      categorias: categoryList,
      metodosPago: Object.keys(paymentMethodsSet),
      destinosIngreso: liquidezItems.length > 0
        ? liquidezItems.map(function(i) { return i.nombre; })
        : DEFAULT_INCOME_DESTINATIONS
    }
  };
}

/**
 * Lee la pestaña "Creditos" (B5:I15 hasta fila "Total =") y calcula días restantes
 * para corte/pago, uso de línea (%) y total a pagar para no generar intereses.
 */
function buildCreditos_(ss) {
  const sh = ss.getSheetByName('Creditos');
  if (!sh) {
    return {
      disponible: false,
      totalDisponible: 0,
      totalLinea: 0,
      totalDeuda: 0,
      totalPagoNoIntereses: 0,
      totalFuturo: 0,
      tarjetas: []
    };
  }

  const maxRows = Math.max(15, Math.min(sh.getLastRow(), 30));
  const values = sh.getRange(1, 1, maxRows, 10).getValues();
  const display = sh.getRange(1, 1, maxRows, 10).getDisplayValues();
  const tarjetas = [];
  let totalDisponible = 0;
  let totalLinea = 0;
  let totalDeuda = 0;
  let totalPagoNoIntereses = 0;
  let totalFuturo = 0;

  for (let r = 3; r < values.length; r++) {
    const nombre = String(display[r][1] || '').trim();
    const colD = String(display[r][3] || '').trim().toLowerCase();
    if (colD.indexOf('total') !== -1 || nombre.toLowerCase().indexOf('total') !== -1) {
      totalDisponible = round2_(toNumber_(values[r][4]));
      totalLinea = round2_(toNumber_(values[r][5]));
      totalDeuda = round2_(toNumber_(values[r][6]));
      totalPagoNoIntereses = round2_(toNumber_(values[r][7]));
      totalFuturo = round2_(toNumber_(values[r][8]));
      break;
    }
    if (!nombre || nombre.toLowerCase() === 'nombre' || nombre.toLowerCase() === 'creditos') {
      continue;
    }
    const fechaCorte = String(display[r][2] || '').trim();
    const fechaPago = String(display[r][3] || '').trim();
    const saldoDisp = round2_(toNumber_(values[r][4]));
    const linea = round2_(toNumber_(values[r][5]));
    const saldoTotal = round2_(toNumber_(values[r][6]));
    const saldoFecha = round2_(toNumber_(values[r][7]));
    const saldoFuturo = round2_(toNumber_(values[r][8]));

    const diaCorte = extractDayOfMonth_(fechaCorte);
    const diaPago = extractDayOfMonth_(fechaPago);
    const diasParaPago = diaPago > 0 ? daysUntilDayOfMonth_(diaPago) : 99;
    const diasParaCorte = diaCorte > 0 ? daysUntilDayOfMonth_(diaCorte) : 99;
    const usoPct = linea > 0 ? Math.round((saldoTotal / linea) * 1000) / 10 : 0;

    tarjetas.push({
      nombre: nombre,
      fechaCorte: fechaCorte,
      fechaPago: fechaPago,
      diaCorte: diaCorte,
      diaPago: diaPago,
      diasParaCorte: diasParaCorte,
      diasParaPago: diasParaPago,
      saldoDisponible: saldoDisp,
      lineaCredito: linea,
      saldoTotal: saldoTotal,
      saldoFecha: saldoFecha, // monto para no generar intereses
      saldoFuturo: saldoFuturo,
      usoPct: usoPct
    });
  }

  if (totalLinea === 0 && tarjetas.length > 0) {
    tarjetas.forEach(function(t) {
      totalDisponible += t.saldoDisponible;
      totalLinea += t.lineaCredito;
      totalDeuda += t.saldoTotal;
      totalPagoNoIntereses += t.saldoFecha;
      totalFuturo += t.saldoFuturo;
    });
  }

  // Ordenar por próxima fecha de pago (priorizando las que sí tienen saldo a la fecha > 0)
  tarjetas.sort(function(a, b) {
    const aHasDue = a.saldoFecha > 0 ? 0 : 1;
    const bHasDue = b.saldoFecha > 0 ? 0 : 1;
    if (aHasDue !== bHasDue) return aHasDue - bHasDue;
    return a.diasParaPago - b.diasParaPago;
  });

  return {
    disponible: true,
    totalDisponible: round2_(totalDisponible),
    totalLinea: round2_(totalLinea),
    totalDeuda: round2_(totalDeuda),
    totalPagoNoIntereses: round2_(totalPagoNoIntereses),
    totalFuturo: round2_(totalFuturo),
    usoGlobalPct: totalLinea > 0 ? Math.round((totalDeuda / totalLinea) * 1000) / 10 : 0,
    tarjetas: tarjetas
  };
}

/**
 * Calcula la proyección diaria compuesta para Cetes (6% anual) y GBM (3.5% anual)
 * tomando como base el saldo y fecha registrados en Liquidez (B4:D8).
 */
function buildInversiones_(liquidezItems, tz) {
  const configs = [
    { match: 'cetes', nombre: 'Cetes', rate: CETES_ANNUAL_RATE },
    { match: 'gbm', nombre: 'GBM', rate: GBM_ANNUAL_RATE }
  ];
  const today = new Date();
  const todayMid = new Date(today.getFullYear(), today.getMonth(), today.getDate(), 12, 0, 0);
  const items = [];
  let totalBase = 0;
  let totalProyectado = 0;
  let totalGanancia = 0;
  let totalMensualEst = 0;

  configs.forEach(function(cfg) {
    let found = null;
    for (let i = 0; i < liquidezItems.length; i++) {
      if (String(liquidezItems[i].nombre || '').toLowerCase().indexOf(cfg.match) !== -1) {
        found = liquidezItems[i];
        break;
      }
    }
    const saldoBase = found ? toNumber_(found.monto) : 0;
    const fechaBaseStr = found ? String(found.fecha || '').trim() : '';
    const baseDate = parseSpanishOrIsoDate_(fechaBaseStr);
    let dias = 0;
    if (baseDate) {
      const diffMs = todayMid.getTime() - baseDate.getTime();
      dias = Math.max(0, Math.round(diffMs / 86400000));
    }

    const dailyRate = cfg.rate / 365;
    const saldoHoy = saldoBase * Math.pow(1 + dailyRate, dias);
    const ganancia = saldoHoy - saldoBase;
    const interesDiario = saldoHoy * dailyRate;
    const interesMensual = saldoHoy * (cfg.rate / 12);
    const interesAnual = saldoHoy * cfg.rate;
    const proy30d = saldoHoy * Math.pow(1 + dailyRate, 30);

    totalBase += saldoBase;
    totalProyectado += saldoHoy;
    totalGanancia += ganancia;
    totalMensualEst += interesMensual;

    items.push({
      nombre: found ? found.nombre : cfg.nombre,
      tasaAnualPct: round2_(cfg.rate * 100),
      saldoBase: round2_(saldoBase),
      fechaBase: fechaBaseStr || Utilities.formatDate(todayMid, tz, 'dd/MM/yyyy'),
      diasTranscurridos: dias,
      saldoProyectadoHoy: round2_(saldoHoy),
      gananciaAcumulada: round2_(ganancia),
      interesDiario: round2_(interesDiario),
      interesMensual: round2_(interesMensual),
      interesAnual: round2_(interesAnual),
      proyeccion30d: round2_(proy30d)
    });
  });

  return {
    totalBase: round2_(totalBase),
    totalProyectadoHoy: round2_(totalProyectado),
    totalGananciaAcumulada: round2_(totalGanancia),
    totalMensualEstimado: round2_(totalMensualEst),
    cuentas: items
  };
}

/**
 * Actualiza el saldo real o proyectado de Cetes o GBM en la tabla de Liquidez (B4:D8).
 */
function updateInvestmentBalance_(ss, payload) {
  const monthlySheets = listMonthlySheets_(ss);
  const sheet = resolveTargetSheet_(ss, payload.sheet, monthlySheets);
  const cuenta = String(payload.cuenta || '').trim().toLowerCase();
  const monto = round2_(toNumber_(payload.monto));
  if (!cuenta || monto < 0) {
    return { ok: false, error: 'Cuenta o monto inválido.' };
  }

  const labels = sheet.getRange(4, 2, 5, 1).getDisplayValues();
  let updated = false;
  for (let i = 0; i < labels.length; i++) {
    const lbl = String(labels[i][0] || '').trim().toLowerCase();
    if (lbl === cuenta || lbl.indexOf(cuenta) !== -1) {
      const row = 4 + i;
      sheet.getRange(row, 3).setValue(monto).setNumberFormat(' $ #,##0.00 ');
      const today = new Date();
      sheet.getRange(row, 4).setValue(new Date(today.getFullYear(), today.getMonth(), today.getDate(), 12, 0, 0))
        .setNumberFormat('d/M/yyyy');
      updated = true;
      break;
    }
  }

  if (!updated) {
    return { ok: false, error: 'No se encontró la cuenta "' + payload.cuenta + '" en Liquidez.' };
  }
  SpreadsheetApp.flush();
  const summary = buildSummary_(ss, sheet.getName());
  summary.message = payload.cuenta + ' actualizado en "' + sheet.getName() + '"';
  return summary;
}

function extractDayOfMonth_(text) {
  const m = String(text || '').match(/(\d{1,2})/);
  if (!m) return 0;
  const d = parseInt(m[1], 10);
  return (d >= 1 && d <= 31) ? d : 0;
}

function daysUntilDayOfMonth_(targetDay) {
  const now = new Date();
  const y = now.getFullYear();
  const m = now.getMonth();
  const today = new Date(y, m, now.getDate(), 12, 0, 0);

  const daysInThisMonth = new Date(y, m + 1, 0).getDate();
  const candidate1 = new Date(y, m, Math.min(targetDay, daysInThisMonth), 12, 0, 0);
  if (candidate1.getTime() >= today.getTime()) {
    return Math.round((candidate1.getTime() - today.getTime()) / 86400000);
  }
  const daysInNextMonth = new Date(y, m + 2, 0).getDate();
  const candidate2 = new Date(y, m + 1, Math.min(targetDay, daysInNextMonth), 12, 0, 0);
  return Math.round((candidate2.getTime() - today.getTime()) / 86400000);
}

function parseSpanishOrIsoDate_(str) {
  if (!str) return null;
  const dmy = String(str).match(/^(\d{1,2})\/(\d{1,2})\/(\d{4})$/);
  if (dmy) {
    return new Date(parseInt(dmy[3], 10), parseInt(dmy[2], 10) - 1, parseInt(dmy[1], 10), 12, 0, 0);
  }
  const iso = String(str).match(/^(\d{4})-(\d{1,2})-(\d{1,2})$/);
  if (iso) {
    return new Date(parseInt(iso[1], 10), parseInt(iso[2], 10) - 1, parseInt(iso[3], 10), 12, 0, 0);
  }
  return null;
}

/**
 * Registra un nuevo gasto en G4:K justo después del último movimiento antes de "Total =".
 * Si las filas antes de "Total =" están llenas, inserta automáticamente una fila arriba de "Total ="
 * para que las fórmulas SUM y SUMIF se expandan sin romperse.
 */
function addExpense_(ss, payload) {
  const monthlySheets = listMonthlySheets_(ss);
  const sheet = resolveTargetSheet_(ss, payload.sheet, monthlySheets);

  const monto = round2_(toNumber_(payload.monto));
  if (!(monto > 0)) {
    return { ok: false, error: 'El monto del gasto debe ser mayor a 0.' };
  }
  const categoria = String(payload.categoria || 'Comida').trim();
  const descripcion = String(payload.descripcion || '').trim();
  const metodoPago = String(payload.metodoPago || 'Efectivo').trim();
  const fechaDate = parseInputDate_(payload.fecha);

  const lock = LockService.getDocumentLock();
  lock.waitLock(10000);
  try {
    const lastRow = Math.max(sheet.getLastRow(), 58);
    const display = sheet.getRange(1, 1, lastRow, 12).getDisplayValues();
    const values = sheet.getRange(1, 1, lastRow, 12).getValues();
    const totalIdx = findExpenseTotalRowIndex_(display); // 0-based index of "Total =" row (e.g. 56 -> Row 57)
    const totalRow1Based = totalIdx + 1;

    // Buscar la última fila ocupada entre fila 4 (idx 3) y totalIdx - 1
    let lastOccupiedIdx = 2; // idx 2 = fila 3 (encabezados)
    for (let r = 3; r < totalIdx; r++) {
      const cat = String(display[r][7] || '').trim();
      const desc = String(display[r][8] || '').trim();
      const amt = toNumber_(values[r][9]);
      if (cat || desc || amt !== 0) {
        lastOccupiedIdx = r;
      }
    }

    let targetRow1Based = lastOccupiedIdx + 2; // siguiente fila (1-based)
    if (targetRow1Based >= totalRow1Based) {
      sheet.insertRowBefore(totalRow1Based);
      targetRow1Based = totalRow1Based;
    }

    // Escribir G..K (columnas 7..11)
    const targetRange = sheet.getRange(targetRow1Based, 7, 1, 5);
    targetRange.setValues([[fechaDate, categoria, descripcion, monto, metodoPago]]);
    sheet.getRange(targetRow1Based, 7).setNumberFormat('d/M/yyyy');
    sheet.getRange(targetRow1Based, 10).setNumberFormat(' $ #,##0.00 ');

    // Actualizar fecha de última modificación y saldo (si no usa fórmula) en Liquidez
    updateLiquidityDate_(sheet, metodoPago, fechaDate);
    adjustLiquidityIfStatic_(sheet, metodoPago, -monto);

    // Asegurar que las fórmulas SUMIF de Presupuesto y Liquidez cubran targetRow1Based
    ensureSumIfCoverage_(sheet, targetRow1Based);

    // Actualizar automáticamente pestaña Creditos (compra con TC o abono/pago a TC)
    let creditMsg = '';
    const matchedPayCard = matchCreditCardName_(metodoPago, getCreditCardNames_(ss));
    if (matchedPayCard) {
      if (applyCreditCardDelta_(ss, matchedPayCard, monto)) {
        creditMsg = ' · Crédito actualizado (' + matchedPayCard + ')';
      }
    } else {
      const catNorm = normalizeCardKey_(categoria);
      const abonoHint = String(payload.tarjetaAbono || '').trim();
      if (abonoHint || catNorm.indexOf('tarjeta') !== -1 || catNorm.indexOf('credito') !== -1) {
        const targetCard = matchCreditCardName_(abonoHint || descripcion, getCreditCardNames_(ss));
        if (targetCard && applyCreditCardDelta_(ss, targetCard, -monto)) {
          creditMsg = ' · Abono aplicado a ' + targetCard;
        }
      }
    }

    SpreadsheetApp.flush();
    const summary = buildSummary_(ss, sheet.getName());
    summary.message = 'Gasto registrado en "' + sheet.getName() + '"' + creditMsg;
    return summary;
  } finally {
    lock.releaseLock();
  }
}

/**
 * Registra un nuevo ingreso en B13:E30.
 * Si B13:E30 se llena, inserta fila antes de la fila 30 para mantener el rango SUMIF(D13:D30,...).
 */
function addIncome_(ss, payload) {
  const monthlySheets = listMonthlySheets_(ss);
  const sheet = resolveTargetSheet_(ss, payload.sheet, monthlySheets);

  const monto = round2_(toNumber_(payload.monto));
  if (!(monto > 0)) {
    return { ok: false, error: 'El monto del ingreso debe ser mayor a 0.' };
  }
  const concepto = String(payload.concepto || payload.descripcion || 'Ingreso').trim();
  const destino = String(payload.destino || payload.metodoPago || 'Nomina').trim();
  const fechaDate = parseInputDate_(payload.fecha);

  // Si el destino es una tarjeta de crédito, se trata de un abono/devolución directo a TC
  const matchedDestCard = matchCreditCardName_(destino, getCreditCardNames_(ss));
  if (matchedDestCard) {
    const cLock = LockService.getDocumentLock();
    cLock.waitLock(10000);
    try {
      applyCreditCardDelta_(ss, matchedDestCard, -monto);
      SpreadsheetApp.flush();
    } finally {
      cLock.releaseLock();
    }
    const summary = buildSummary_(ss, sheet.getName());
    summary.message = 'Abono aplicado a ' + matchedDestCard;
    return summary;
  }

  const lock = LockService.getDocumentLock();
  lock.waitLock(10000);
  try {
    const maxCheckRow = 35;
    const values = sheet.getRange(1, 1, maxCheckRow, 6).getValues();
    const display = sheet.getRange(1, 1, maxCheckRow, 6).getDisplayValues();

    let lastOccupiedIdx = 11; // idx 11 = fila 12 (encabezados de Ingresos)
    for (let r = 12; r < 30 && r < values.length; r++) {
      const cText = String(display[r][1] || '').trim();
      const cAmt = toNumber_(values[r][2]);
      if (cText || cAmt !== 0) {
        lastOccupiedIdx = r;
      }
    }

    let targetRow1Based = lastOccupiedIdx + 2;
    if (targetRow1Based >= 30) {
      sheet.insertRowBefore(30);
      targetRow1Based = 30;
    }

    // Escribir B..E (columnas 2..5): Concepto, Monto, Destino, Fecha
    sheet.getRange(targetRow1Based, 2, 1, 4).setValues([[concepto, monto, destino, fechaDate]]);
    sheet.getRange(targetRow1Based, 3).setNumberFormat(' $ #,##0.00 ');
    sheet.getRange(targetRow1Based, 5).setNumberFormat('d/M/yyyy');

    updateLiquidityDate_(sheet, destino, fechaDate);
    adjustLiquidityIfStatic_(sheet, destino, monto);
    SpreadsheetApp.flush();
  } finally {
    lock.releaseLock();
  }

  const summary = buildSummary_(ss, sheet.getName());
  summary.message = 'Ingreso registrado en "' + sheet.getName() + '"';
  return summary;
}

/**
 * Normaliza nombres de tarjetas para emparejar "TC Banorte Clasic", "Banorte Clásica", "TC Amex", etc.
 */
function normalizeCardKey_(raw) {
  let s = String(raw || '').trim().toLowerCase();
  s = s.replace(/á/g, 'a').replace(/é/g, 'e').replace(/í/g, 'i').replace(/ó/g, 'o').replace(/ú/g, 'u').replace(/ñ/g, 'n');
  s = s.replace(/\b(t\.c\.|tc|tarjeta|tarjetas|de|credito)\b/g, ' ');
  s = s.replace(/american\s*express/g, 'amex');
  s = s.replace(/\bclassic\b|\bclasic\b/g, 'clasica');
  s = s.replace(/\boro\b/g, 'gold');
  s = s.replace(/[^a-z0-9]+/g, ' ').trim();
  return s;
}

function getCreditCardNames_(ss) {
  const sh = ss.getSheetByName('Creditos');
  if (!sh) return [];
  const maxRows = Math.max(15, Math.min(sh.getLastRow(), 30));
  const display = sh.getRange(1, 2, maxRows, 3).getDisplayValues(); // B..D
  const names = [];
  for (let r = 3; r < display.length; r++) {
    const nombre = String(display[r][0] || '').trim();
    const colD = String(display[r][2] || '').trim().toLowerCase();
    if (colD.indexOf('total') !== -1 || nombre.toLowerCase().indexOf('total') !== -1) break;
    if (!nombre || nombre.toLowerCase() === 'nombre' || nombre.toLowerCase() === 'creditos') continue;
    names.push(nombre);
  }
  return names;
}

function matchCreditCardName_(raw, cardNames) {
  const target = normalizeCardKey_(raw);
  if (!target || !cardNames || cardNames.length === 0) return '';
  // Reject obvious liquid accounts
  if (target === 'nomina' || target === 'efectivo' || target === 'vales despensa' || target === 'cetes' || target === 'gbm') {
    return '';
  }
  for (let i = 0; i < cardNames.length; i++) {
    const nk = normalizeCardKey_(cardNames[i]);
    if (nk && nk === target) return cardNames[i];
  }
  for (let i = 0; i < cardNames.length; i++) {
    const nk = normalizeCardKey_(cardNames[i]);
    if (!nk) continue;
    if (target.indexOf(nk) !== -1 || nk.indexOf(target) !== -1) return cardNames[i];
  }
  // Token overlap fallback (e.g. "banorte clasica")
  const tTokens = target.split(' ').filter(function(x) { return x.length >= 2; });
  let best = '';
  let bestScore = 0;
  for (let i = 0; i < cardNames.length; i++) {
    const cTokens = normalizeCardKey_(cardNames[i]).split(' ').filter(function(x) { return x.length >= 2; });
    if (cTokens.length === 0) continue;
    let score = 0;
    for (let j = 0; j < cTokens.length; j++) {
      if (tTokens.indexOf(cTokens[j]) !== -1) score++;
    }
    if (score === cTokens.length && score > bestScore) {
      best = cardNames[i];
      bestScore = score;
    }
  }
  return best;
}

/**
 * Ajusta una tarjeta en la pestaña "Creditos":
 *   deltaDeuda > 0 => COMPRA (resta Disponible, suma Saldo Total / Final)
 *   deltaDeuda < 0 => ABONO/PAGO (suma Disponible, resta Saldo Total y Saldo a la Fecha si aplica)
 * Respeta fórmulas existentes en Col E, G o H.
 */
function applyCreditCardDelta_(ss, cardHint, deltaDeuda) {
  const sh = ss.getSheetByName('Creditos');
  if (!sh || !cardHint || !deltaDeuda) return false;
  const maxRows = Math.max(15, Math.min(sh.getLastRow(), 30));
  const values = sh.getRange(1, 1, maxRows, 10).getValues();
  const display = sh.getRange(1, 1, maxRows, 10).getDisplayValues();
  const formulas = sh.getRange(1, 1, maxRows, 10).getFormulas();

  const cardNames = [];
  const rowMap = {};
  for (let r = 3; r < values.length; r++) {
    const nombre = String(display[r][1] || '').trim();
    const colD = String(display[r][3] || '').trim().toLowerCase();
    if (colD.indexOf('total') !== -1 || nombre.toLowerCase().indexOf('total') !== -1) break;
    if (!nombre || nombre.toLowerCase() === 'nombre' || nombre.toLowerCase() === 'creditos') continue;
    cardNames.push(nombre);
    rowMap[nombre] = r;
  }

  const matched = matchCreditCardName_(cardHint, cardNames);
  if (!matched) return false;

  const r = rowMap[matched];
  const row1Based = r + 1;
  const oldDisp = toNumber_(values[r][4]);     // Col E
  const linea = toNumber_(values[r][5]);       // Col F
  const oldTotal = toNumber_(values[r][6]);    // Col G
  const oldFecha = toNumber_(values[r][7]);    // Col H

  const formulaE = String(formulas[r][4] || '').trim();
  const formulaG = String(formulas[r][6] || '').trim();
  const formulaH = String(formulas[r][7] || '').trim();

  const newTotal = Math.max(0, round2_(oldTotal + deltaDeuda));
  const newDisp = linea > 0
    ? Math.min(linea, Math.max(0, round2_(oldDisp - deltaDeuda)))
    : Math.max(0, round2_(oldDisp - deltaDeuda));

  if (!formulaG) {
    sh.getRange(row1Based, 7).setValue(newTotal).setNumberFormat(' $ #,##0.00 ');
  }
  if (!formulaE) {
    sh.getRange(row1Based, 5).setValue(newDisp).setNumberFormat(' $ #,##0.00 ');
  }

  if (deltaDeuda < 0 && oldFecha > 0 && !formulaH) {
    const newFecha = Math.max(0, round2_(oldFecha + deltaDeuda));
    sh.getRange(row1Based, 8).setValue(newFecha).setNumberFormat(' $ #,##0.00 ');
  }
  return true;
}

/**
 * Acción explícita "creditPayment": aplica un abono o pago a una tarjeta de crédito.
 * Si origen !== 'directo', también registra el egreso en la hoja mensual (categoría "Tarjetas de Credito").
 */
function payCreditCard_(ss, payload) {
  const tarjeta = String(payload.tarjeta || payload.card || '').trim();
  const monto = round2_(toNumber_(payload.monto));
  const origen = String(payload.origen || 'Nomina').trim();
  if (!tarjeta || !(monto > 0)) {
    return { ok: false, error: 'Tarjeta o monto de abono inválido.' };
  }

  if (origen.toLowerCase() === 'directo') {
    const lock = LockService.getDocumentLock();
    lock.waitLock(10000);
    try {
      const ok = applyCreditCardDelta_(ss, tarjeta, -monto);
      if (!ok) {
        return { ok: false, error: 'No se encontró la tarjeta "' + tarjeta + '" en la pestaña Creditos.' };
      }
      SpreadsheetApp.flush();
    } finally {
      lock.releaseLock();
    }
    const monthlySheets = listMonthlySheets_(ss);
    const sheet = resolveTargetSheet_(ss, payload.sheet, monthlySheets);
    const summary = buildSummary_(ss, sheet.getName());
    summary.message = 'Abono aplicado a ' + tarjeta;
    return summary;
  }

  // Pago desde cuenta líquida (Nomina / Efectivo): registrar gasto y restar deuda en Creditos
  const expPayload = {
    sheet: payload.sheet,
    monto: monto,
    fecha: payload.fecha,
    categoria: 'Tarjetas de Credito',
    descripcion: String(payload.descripcion || ('Abono ' + tarjeta)).trim(),
    metodoPago: origen,
    tarjetaAbono: tarjeta
  };
  return addExpense_(ss, expPayload);
}

/**
 * Crea una nueva pestaña para el mes actual duplicando la plantilla "Datos".
 */
function createCurrentMonthSheet_(ss, customName) {
  const targetName = String(customName || currentSpanishMonthName_()).trim();
  const existing = ss.getSheetByName(targetName);
  if (existing) {
    return buildSummary_(ss, targetName);
  }
  const template = ss.getSheetByName(TEMPLATE_SHEET_NAME);
  if (!template) {
    return { ok: false, error: 'No se encontró la pestaña plantilla "' + TEMPLATE_SHEET_NAME + '".' };
  }
  const copy = template.copyTo(ss);
  copy.setName(targetName);
  ss.setActiveSheet(copy);
  ss.moveActiveSheet(1);
  SpreadsheetApp.flush();

  const summary = buildSummary_(ss, targetName);
  summary.message = 'Pestaña "' + targetName + '" creada desde "' + TEMPLATE_SHEET_NAME + '"';
  return summary;
}

/**
 * En la plantilla original algunas fórmulas SUMIF tenían fin en H31, H35, H45 o K52.
 * Si se inserta un movimiento en una fila posterior (ej. fila 43), extiende el límite de esa fórmula SUMIF
 * únicamente si su rango actual quedaba corto, sin alterar la lógica del usuario.
 */
function ensureSumIfCoverage_(sheet, writtenRow) {
  // Revisar O4:O13 (Presupuesto V. Actual)
  const presFormulas = sheet.getRange(4, 15, 10, 1).getFormulas();
  let presChanged = false;
  for (let i = 0; i < presFormulas.length; i++) {
    const f = presFormulas[i][0];
    if (!f) continue;
    const updated = expandRangeEndIfShorter_(f, writtenRow);
    if (updated !== f) {
      presFormulas[i][0] = updated;
      presChanged = true;
    }
  }
  if (presChanged) {
    sheet.getRange(4, 15, 10, 1).setFormulas(presFormulas);
  }

  // Revisar C4:C8 (todas las cuentas de Liquidez: Nomina, Efectivo, Cetes, GBM, Vales)
  const liqFormulas = sheet.getRange(4, 3, 5, 1).getFormulas();
  let liqChanged = false;
  for (let i = 0; i < liqFormulas.length; i++) {
    const f = liqFormulas[i][0];
    if (!f) continue;
    const updated = expandExpenseRangeInLiquidity_(f, writtenRow);
    if (updated !== f) {
      liqFormulas[i][0] = updated;
      liqChanged = true;
    }
  }
  if (liqChanged) {
    sheet.getRange(4, 3, 5, 1).setFormulas(liqFormulas);
  }
}

function expandRangeEndIfShorter_(formula, minRow) {
  return formula.replace(/([HJ]\$?4:[HJ]\$?)(\d+)/gi, function(match, prefix, endNumStr) {
    const currentEnd = parseInt(endNumStr, 10);
    if (!isNaN(currentEnd) && currentEnd < minRow) {
      return prefix + Math.max(minRow, 56);
    }
    return match;
  });
}

function expandExpenseRangeInLiquidity_(formula, minRow) {
  return formula.replace(/([KJ]\$?4:[KJ]\$?)(\d+)/gi, function(match, prefix, endNumStr) {
    const currentEnd = parseInt(endNumStr, 10);
    if (!isNaN(currentEnd) && currentEnd < minRow) {
      return prefix + Math.max(minRow, 56);
    }
    return match;
  });
}

function adjustLiquidityIfStatic_(sheet, accountName, delta) {
  if (!accountName || !delta) return;
  const target = normalizeCardKey_(accountName);
  if (!target) return;
  const labels = sheet.getRange(4, 2, 5, 1).getDisplayValues();
  const formulas = sheet.getRange(4, 3, 5, 1).getFormulas();
  const values = sheet.getRange(4, 3, 5, 1).getValues();
  for (let i = 0; i < labels.length; i++) {
    const lblNorm = normalizeCardKey_(labels[i][0]);
    if (lblNorm && lblNorm === target) {
      if (!String(formulas[i][0] || '').trim()) {
        const current = toNumber_(values[i][0]);
        sheet.getRange(4 + i, 3).setValue(round2_(current + delta)).setNumberFormat(' $ #,##0.00 ');
      }
      break;
    }
  }
}

function updateLiquidityDate_(sheet, accountName, dateObj) {
  if (!accountName) return;
  const target = normalizeCardKey_(accountName);
  const labels = sheet.getRange(4, 2, 5, 1).getDisplayValues();
  for (let i = 0; i < labels.length; i++) {
    if (normalizeCardKey_(labels[i][0]) === target) {
      const cell = sheet.getRange(4 + i, 4);
      cell.setValue(dateObj);
      cell.setNumberFormat('d/M/yyyy');
      break;
    }
  }
}

function findExpenseTotalRowIndex_(displayRows) {
  for (let r = 3; r < displayRows.length; r++) {
    const colI = String((displayRows[r] && displayRows[r][8]) || '').trim().toLowerCase();
    const colH = String((displayRows[r] && displayRows[r][7]) || '').trim().toLowerCase();
    if (colI.indexOf('total') === 0 || colH.indexOf('total') === 0) {
      return r;
    }
  }
  return Math.min(56, displayRows.length); // Fila 57 por defecto (idx 56)
}

function findIncomeLimitRowIndex_(displayRows) {
  for (let r = 12; r < Math.min(displayRows.length, 45); r++) {
    const colB = String((displayRows[r] && displayRows[r][1]) || '').trim().toLowerCase();
    if (colB.indexOf('total') === 0) {
      return r;
    }
  }
  return Math.min(35, displayRows.length);
}

function toNumber_(val) {
  if (typeof val === 'number') return isNaN(val) ? 0 : val;
  if (!val) return 0;
  const cleaned = String(val).replace(/[^0-9.\-]/g, '');
  const n = parseFloat(cleaned);
  return isNaN(n) ? 0 : n;
}

function round2_(n) {
  return Math.round((n + Number.EPSILON) * 100) / 100;
}

function parseInputDate_(dateStr) {
  if (dateStr) {
    // Soporta YYYY-MM-DD
    const iso = String(dateStr).trim().match(/^(\d{4})-(\d{1,2})-(\d{1,2})$/);
    if (iso) {
      return new Date(parseInt(iso[1], 10), parseInt(iso[2], 10) - 1, parseInt(iso[3], 10), 12, 0, 0);
    }
    // Soporta DD/MM/YYYY
    const dmy = String(dateStr).trim().match(/^(\d{1,2})\/(\d{1,2})\/(\d{4})$/);
    if (dmy) {
      return new Date(parseInt(dmy[3], 10), parseInt(dmy[2], 10) - 1, parseInt(dmy[1], 10), 12, 0, 0);
    }
  }
  const now = new Date();
  return new Date(now.getFullYear(), now.getMonth(), now.getDate(), 12, 0, 0);
}

function formatCellDate_(rawVal, dispVal, tz) {
  if (rawVal instanceof Date && !isNaN(rawVal.getTime())) {
    return Utilities.formatDate(rawVal, tz, 'dd/MM/yyyy');
  }
  return String(dispVal || '').trim();
}

function toIsoDate_(rawVal, dispVal, tz) {
  if (rawVal instanceof Date && !isNaN(rawVal.getTime())) {
    return Utilities.formatDate(rawVal, tz, 'yyyy-MM-dd');
  }
  const dmy = String(dispVal || '').trim().match(/^(\d{1,2})\/(\d{1,2})\/(\d{4})$/);
  if (dmy) {
    const dd = ('0' + dmy[1]).slice(-2);
    const mm = ('0' + dmy[2]).slice(-2);
    return dmy[3] + '-' + mm + '-' + dd;
  }
  return '';
}

/**
 * Mini Web App Móvil (PWA) servida directamente cuando abres la URL del script en el navegador del celular.
 */
function buildMobileWebAppHtml_() {
  return `<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="UTF-8" />
<title>Mis Finanzas</title>
<meta name="theme-color" content="#0B131E" />
<style>
  :root {
    --bg: #0B131E;
    --surface: #121D2B;
    --surface-2: #19273A;
    --border: rgba(148, 163, 184, 0.16);
    --text: #F1F5F9;
    --muted: #94A3B8;
    --accent: #10B981;
    --accent-soft: rgba(16, 185, 129, 0.14);
    --warn: #F59E0B;
    --danger: #EF4444;
    --radius: 16px;
  }
  * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
  body {
    margin: 0; padding: 0 0 92px;
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
    background: var(--bg); color: var(--text);
  }
  header {
    position: sticky; top: 0; z-index: 20;
    background: rgba(11, 19, 30, 0.92); backdrop-filter: blur(10px);
    border-bottom: 1px solid var(--border);
    padding: 14px 16px;
    display: flex; align-items: center; justify-content: space-between; gap: 10px;
  }
  .title-wrap h1 { margin: 0; font-size: 17px; font-weight: 700; letter-spacing: -0.01em; }
  .title-wrap p { margin: 2px 0 0; font-size: 12px; color: var(--muted); }
  select, input, button {
    font: inherit; color: var(--text);
  }
  .sheet-select {
    background: var(--surface-2); border: 1px solid var(--border);
    border-radius: 10px; padding: 8px 10px; font-size: 13px; font-weight: 600;
  }
  main { padding: 14px 16px; max-width: 560px; margin: 0 auto; display: grid; gap: 14px; }
  .card {
    background: var(--surface); border: 1px solid var(--border);
    border-radius: var(--radius); padding: 16px;
  }
  .card-label { font-size: 12px; text-transform: uppercase; letter-spacing: 0.05em; color: var(--muted); }
  .big-amount { font-size: 28px; font-weight: 800; margin: 6px 0 12px; font-variant-numeric: tabular-nums; }
  .accounts-grid { display: grid; grid-template-columns: repeat(2, 1fr); gap: 8px; }
  .acc-item {
    background: var(--surface-2); border-radius: 12px; padding: 10px 12px;
    display: flex; flex-direction: column; gap: 2px;
  }
  .acc-name { font-size: 12px; color: var(--muted); }
  .acc-val { font-size: 14px; font-weight: 700; font-variant-numeric: tabular-nums; }
  .bar-track { height: 8px; background: var(--surface-2); border-radius: 999px; overflow: hidden; margin: 8px 0; }
  .bar-fill { height: 100%; border-radius: 999px; transition: width 0.25s ease; }
  .budget-list { display: grid; gap: 10px; margin-top: 12px; }
  .b-row { display: grid; gap: 4px; }
  .b-head { display: flex; justify-content: space-between; font-size: 13px; }
  .badge {
    font-size: 11px; padding: 2px 8px; border-radius: 999px; font-weight: 600;
  }
  .badge-danger { background: rgba(239,68,68,0.16); color: #FCA5A5; }
  .badge-warn { background: rgba(245,158,11,0.16); color: #FCD34D; }
  .badge-ok { background: var(--accent-soft); color: #6EE7B7; }
  .filters { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; margin: 10px 0; }
  .filters select, .search-input {
    width: 100%; background: var(--surface-2); border: 1px solid var(--border);
    border-radius: 10px; padding: 9px 10px; font-size: 13px;
  }
  .mov-list { display: grid; gap: 8px; margin-top: 8px; }
  .mov-item {
    display: flex; justify-content: space-between; align-items: center;
    padding: 10px 12px; background: var(--surface-2); border-radius: 12px;
  }
  .mov-title { font-size: 14px; font-weight: 600; }
  .mov-sub { font-size: 12px; color: var(--muted); margin-top: 2px; }
  .mov-amt { font-size: 14px; font-weight: 700; font-variant-numeric: tabular-nums; }
  .fab-bar {
    position: fixed; bottom: 0; left: 0; right: 0; z-index: 30;
    background: rgba(11, 19, 30, 0.95); backdrop-filter: blur(10px);
    border-top: 1px solid var(--border); padding: 12px 16px;
    display: flex; gap: 10px; max-width: 560px; margin: 0 auto;
  }
  .btn {
    flex: 1; border: none; border-radius: 12px; padding: 13px;
    font-weight: 700; font-size: 14px; cursor: pointer;
  }
  .btn-expense { background: var(--accent); color: #042419; }
  .btn-income { background: var(--surface-2); color: var(--text); border: 1px solid var(--border); }
  .modal-backdrop {
    position: fixed; inset: 0; background: rgba(0,0,0,0.68);
    display: none; align-items: flex-end; justify-content: center; z-index: 50;
  }
  .modal-backdrop.open { display: flex; }
  .modal {
    background: var(--surface); width: 100%; max-width: 560px;
    border-radius: 20px 20px 0 0; padding: 20px 16px 26px;
    border-top: 1px solid var(--border); display: grid; gap: 12px;
  }
  .field { display: grid; gap: 5px; }
  .field label { font-size: 12px; color: var(--muted); }
  .field input, .field select {
    background: var(--surface-2); border: 1px solid var(--border);
    border-radius: 10px; padding: 11px 12px; font-size: 15px; width: 100%;
  }
</style>
</head>
<body>
<header>
  <div class="title-wrap">
    <h1>Mis Finanzas</h1>
    <p id="syncLabel">Conectando con Google Sheets...</p>
  </div>
  <select id="sheetSelect" class="sheet-select" onchange="loadData(this.value)"></select>
</header>

<main>
  <section class="card">
    <div class="card-label">Liquidez Disponible</div>
    <div id="liqTotal" class="big-amount">$0.00</div>
    <div id="liqGrid" class="accounts-grid"></div>
  </section>

  <section class="card">
    <div style="display:flex;justify-content:space-between;align-items:baseline;">
      <div class="card-label">Presupuesto Operativo</div>
      <div id="presSummaryText" style="font-size:12px;color:var(--muted);"></div>
    </div>
    <div class="bar-track"><div id="presMainBar" class="bar-fill" style="width:0%;background:var(--accent);"></div></div>
    <div id="alertsBox" style="display:flex;flex-wrap:wrap;gap:6px;margin-top:8px;"></div>
    <div id="budgetList" class="budget-list"></div>
  </section>

  <section class="card">
    <div class="card-label">Movimientos del Mes</div>
    <div class="filters">
      <select id="filterCat" onchange="renderMovements()"><option value="">Todas las categorías</option></select>
      <select id="filterPay" onchange="renderMovements()"><option value="">Todos los medios</option></select>
    </div>
    <input id="filterSearch" class="search-input" placeholder="Buscar descripción..." oninput="renderMovements()" />
    <div id="movList" class="mov-list"></div>
  </section>
</main>

<div class="fab-bar">
  <button class="btn btn-expense" onclick="openModal('gasto')">+ Registrar Gasto</button>
  <button class="btn btn-income" onclick="openModal('ingreso')">+ Ingreso</button>
</div>

<div id="modalBackdrop" class="modal-backdrop" onclick="if(event.target===this)closeModal()">
  <form class="modal" onsubmit="submitForm(event)">
    <div style="display:flex;justify-content:space-between;align-items:center;">
      <strong id="modalTitle" style="font-size:17px;">Nuevo Gasto</strong>
      <button type="button" onclick="closeModal()" style="background:none;border:none;font-size:20px;cursor:pointer;">✕</button>
    </div>
    <input type="hidden" id="formMode" value="gasto" />
    <div class="field">
      <label>Monto (MXN)</label>
      <input type="number" step="0.01" min="0.01" id="fMonto" required placeholder="0.00" />
    </div>
    <div class="field" id="catFieldWrap">
      <label>Categoría</label>
      <select id="fCategoria"></select>
    </div>
    <div class="field">
      <label id="descLabel">Descripción</label>
      <input type="text" id="fDescripcion" required placeholder="Ej. Supermercado, Gasolina..." />
    </div>
    <div class="field">
      <label id="payLabel">Método de Pago</label>
      <select id="fMetodo"></select>
    </div>
    <div class="field">
      <label>Fecha</label>
      <input type="date" id="fFecha" required />
    </div>
    <button id="submitBtn" type="submit" class="btn btn-expense">Guardar en Google Sheet</button>
  </form>
</div>

<script>
let STATE = null;
const fmt = n => new Intl.NumberFormat('es-MX', { style: 'currency', currency: 'MXN' }).format(n || 0);

function loadData(sheetName) {
  document.getElementById('syncLabel').textContent = 'Sincronizando...';
  google.script.run.withSuccessHandler(res => {
    if (!res || !res.ok) {
      document.getElementById('syncLabel').textContent = (res && res.error) || 'Error al cargar';
      return;
    }
    STATE = res;
    renderAll();
  }).runClientAction({ action: 'summary', sheet: sheetName || 'auto' });
}

function renderAll() {
  const s = STATE;
  document.getElementById('syncLabel').textContent = 'Actualizado ' + s.updatedAt;
  const sel = document.getElementById('sheetSelect');
  sel.innerHTML = s.sheets.map(name =>
    '<option value="' + name + '"' + (name === s.activeSheet ? ' selected' : '') + '>' + name + '</option>'
  ).join('');

  document.getElementById('liqTotal').textContent = fmt(s.liquidez.total);
  document.getElementById('liqGrid').innerHTML = s.liquidez.cuentas.map(c =>
    '<div class="acc-item"><span class="acc-name">' + c.nombre + '</span><span class="acc-val">' + fmt(c.monto) + '</span></div>'
  ).join('');

  const p = s.presupuesto;
  document.getElementById('presSummaryText').textContent = fmt(p.actual) + ' de ' + fmt(p.inicial) + ' · Libre: ' + fmt(p.restante);
  const mainBar = document.getElementById('presMainBar');
  mainBar.style.width = Math.min(100, Math.max(0, p.pct)) + '%';
  mainBar.style.background = p.restante < 0 ? 'var(--danger)' : (p.pct >= 80 ? 'var(--warn)' : 'var(--accent)');

  document.getElementById('alertsBox').innerHTML = p.alertas.length
    ? p.alertas.map(a => '<span class="badge ' + (a.status === 'exceeded' ? 'badge-danger' : 'badge-warn') + '">' +
        (a.status === 'exceeded' ? 'Excedido: ' : 'Alerta 80%+: ') + a.concepto + ' (' + fmt(a.restante) + ')</span>').join('')
    : '<span class="badge badge-ok">Presupuesto bajo control</span>';

  document.getElementById('budgetList').innerHTML = p.categorias.map(c => {
    const color = c.status === 'exceeded' ? 'var(--danger)' : (c.status === 'warning' ? 'var(--warn)' : 'var(--accent)');
    return '<div class="b-row"><div class="b-head"><span>' + c.concepto + '</span><span><strong>' + fmt(c.actual) + '</strong> / ' + fmt(c.inicial) + '</span></div>' +
      '<div class="bar-track" style="height:6px;margin:2px 0;"><div class="bar-fill" style="width:' + Math.min(100, Math.max(0, c.pct)) + '%;background:' + color + ';"></div></div></div>';
  }).join('');

  const fCat = document.getElementById('filterCat');
  const prevCat = fCat.value;
  fCat.innerHTML = '<option value="">Todas las categorías</option>' +
    s.catalogos.categorias.concat(['Ingreso']).map(c => '<option value="' + c + '">' + c + '</option>').join('');
  fCat.value = prevCat;

  const fPay = document.getElementById('filterPay');
  const prevPay = fPay.value;
  fPay.innerHTML = '<option value="">Todos los medios</option>' +
    s.catalogos.metodosPago.map(m => '<option value="' + m + '">' + m + '</option>').join('');
  fPay.value = prevPay;

  renderMovements();
}

function renderMovements() {
  if (!STATE) return;
  const cat = document.getElementById('filterCat').value;
  const pay = document.getElementById('filterPay').value;
  const q = document.getElementById('filterSearch').value.trim().toLowerCase();
  const filtered = STATE.movimientos.filter(m => {
    if (cat && m.categoria !== cat) return false;
    if (pay && m.metodoPago !== pay) return false;
    if (q && (m.descripcion + ' ' + m.categoria + ' ' + m.metodoPago).toLowerCase().indexOf(q) === -1) return false;
    return true;
  });
  document.getElementById('movList').innerHTML = filtered.slice(0, 40).map(m =>
    '<div class="mov-item"><div><div class="mov-title">' + m.descripcion + '</div>' +
    '<div class="mov-sub">' + m.fecha + ' · ' + m.categoria + ' · ' + m.metodoPago + '</div></div>' +
    '<div class="mov-amt" style="color:' + (m.tipo === 'ingreso' ? 'var(--accent)' : 'var(--text)') + ';">' +
    (m.tipo === 'ingreso' ? '+' : '-') + fmt(m.monto) + '</div></div>'
  ).join('') || '<p style="color:var(--muted);font-size:13px;text-align:center;">Sin movimientos con estos filtros</p>';
}

function openModal(mode) {
  if (!STATE) return;
  document.getElementById('formMode').value = mode;
  document.getElementById('fFecha').value = new Date().toISOString().slice(0, 10);
  document.getElementById('fMonto').value = '';
  document.getElementById('fDescripcion').value = '';
  if (mode === 'gasto') {
    document.getElementById('modalTitle').textContent = 'Registrar Gasto (' + STATE.activeSheet + ')';
    document.getElementById('catFieldWrap').style.display = 'grid';
    document.getElementById('descLabel').textContent = 'Descripción';
    document.getElementById('payLabel').textContent = 'Método de Pago';
    document.getElementById('fCategoria').innerHTML = STATE.catalogos.categorias.map(c => '<option>' + c + '</option>').join('');
    document.getElementById('fMetodo').innerHTML = STATE.catalogos.metodosPago.map(m => '<option>' + m + '</option>').join('');
  } else {
    document.getElementById('modalTitle').textContent = 'Registrar Ingreso (' + STATE.activeSheet + ')';
    document.getElementById('catFieldWrap').style.display = 'none';
    document.getElementById('descLabel').textContent = 'Concepto del Ingreso';
    document.getElementById('payLabel').textContent = 'Cuenta Destino';
    document.getElementById('fMetodo').innerHTML = STATE.catalogos.destinosIngreso.map(d => '<option>' + d + '</option>').join('');
  }
  document.getElementById('modalBackdrop').classList.add('open');
}

function closeModal() { document.getElementById('modalBackdrop').classList.remove('open'); }

function submitForm(e) {
  e.preventDefault();
  const mode = document.getElementById('formMode').value;
  const btn = document.getElementById('submitBtn');
  btn.disabled = true;
  btn.textContent = 'Guardando...';
  const payload = {
    action: mode === 'gasto' ? 'addExpense' : 'addIncome',
    sheet: STATE.activeSheet,
    monto: parseFloat(document.getElementById('fMonto').value),
    categoria: document.getElementById('fCategoria').value,
    descripcion: document.getElementById('fDescripcion').value,
    concepto: document.getElementById('fDescripcion').value,
    metodoPago: document.getElementById('fMetodo').value,
    destino: document.getElementById('fMetodo').value,
    fecha: document.getElementById('fFecha').value
  };
  google.script.run.withSuccessHandler(res => {
    btn.disabled = false;
    btn.textContent = 'Guardar en Google Sheet';
    if (res && res.ok) {
      STATE = res;
      closeModal();
      renderAll();
    } else {
      alert((res && res.error) || 'No se pudo guardar');
    }
  }).runClientAction(payload);
}

loadData('auto');
</script>
</body>
</html>`;
}
