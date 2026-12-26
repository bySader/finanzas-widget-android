import express from 'express';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { initializeApp, getApps } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { getFirestore, FieldValue, Timestamp } from 'firebase-admin/firestore';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const firebaseConfig = JSON.parse(
  fs.readFileSync(path.join(__dirname, 'firebase-applet-config.json'), 'utf8')
);

const adminApp = getApps().length
  ? getApps()[0]
  : initializeApp({ projectId: firebaseConfig.projectId });

const adminAuth = getAuth(adminApp);
const adminDb = getFirestore(adminApp, firebaseConfig.firestoreDatabaseId);

const APP_RELEASE = {
  versionCode: 22,
  versionName: '2.0.2',
  apkUrl: 'https://github.com/bySader/finanzas-widget-android/raw/main/releases/MisFinanzasWidget-v2.0.2.apk',
  releaseNotes: 'Preparación oficial para Google Play Store (Android 15 / targetSdk 35, aviso destacado de privacidad en notificaciones, enlace de eliminación de cuenta y mejoras de diseño Norte).'
};

const SPANISH_MONTHS = [
  'Enero', 'Febrero', 'Marzo', 'Abril', 'Mayo', 'Junio',
  'Julio', 'Agosto', 'Septiembre', 'Octubre', 'Noviembre', 'Diciembre'
];

const DEFAULT_CATEGORIES = [
  { name: 'Comida', budget: 5000, operational: true },
  { name: 'Servicios', budget: 3000, operational: true },
  { name: 'Transporte y Gasolina', budget: 1800, operational: true },
  { name: 'Hogar y Familia', budget: 4000, operational: true },
  { name: 'Salud', budget: 1000, operational: true },
  { name: 'Entretenimiento', budget: 1200, operational: true },
  { name: 'Ropa', budget: 800, operational: true },
  { name: 'Tarjetas de Credito', budget: 0, operational: false },
  { name: 'Inversión', budget: 0, operational: false }
];

const DEFAULT_ACCOUNTS = [
  { id: 'acc-nomina', name: 'Nomina', type: 'debit', balance: 0, updatedAt: todayIso() },
  { id: 'acc-efectivo', name: 'Efectivo', type: 'cash', balance: 0, updatedAt: todayIso() }
];

function round2(n) {
  const num = Number(n);
  if (!Number.isFinite(num)) return 0;
  return Math.round((num + Number.EPSILON) * 100) / 100;
}

function clampAmount(n) {
  return Math.min(100000000, Math.max(0, round2(n)));
}

function todayIso() {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, '0');
  const d = String(now.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

function isoToDmy(iso) {
  const m = String(iso || '').match(/^(\d{4})-(\d{2})-(\d{2})$/);
  if (!m) return String(iso || '');
  return `${m[3]}/${m[2]}/${m[1]}`;
}

function monthKeyFromIso(iso) {
  const m = String(iso || '').match(/^(\d{4}-\d{2})/);
  if (m) return m[1];
  return todayIso().slice(0, 7);
}

function monthKeyToLabel(monthKey) {
  const m = String(monthKey || '').match(/^(\d{4})-(\d{2})$/);
  if (!m) return currentSpanishMonthLabel();
  const idx = Math.max(0, Math.min(11, parseInt(m[2], 10) - 1));
  return `${SPANISH_MONTHS[idx]} ${m[1]}`;
}

function labelToMonthKey(label) {
  const raw = String(label || '').trim();
  if (!raw || raw === 'auto') return todayIso().slice(0, 7);
  if (/^\d{4}-\d{2}$/.test(raw)) return raw;
  const parts = raw.split(/\s+/);
  if (parts.length >= 2) {
    const idx = SPANISH_MONTHS.findIndex((x) => x.toLowerCase() === parts[0].toLowerCase());
    const yr = parseInt(parts[1], 10);
    if (idx !== -1 && Number.isFinite(yr)) {
      return `${yr}-${String(idx + 1).padStart(2, '0')}`;
    }
  }
  return todayIso().slice(0, 7);
}

function currentSpanishMonthLabel() {
  return monthKeyToLabel(todayIso().slice(0, 7));
}

function normalizeCardKey(raw) {
  let s = String(raw || '').trim().toLowerCase();
  s = s.replace(/á/g, 'a').replace(/é/g, 'e').replace(/í/g, 'i').replace(/ó/g, 'o').replace(/ú/g, 'u').replace(/ñ/g, 'n');
  s = s.replace(/\b(t\.c\.|tc|tarjeta|tarjetas|de|credito)\b/g, ' ');
  s = s.replace(/american\s*express/g, 'amex');
  s = s.replace(/\bclassic\b|\bclasic\b/g, 'clasica');
  s = s.replace(/\boro\b/g, 'gold');
  s = s.replace(/[^a-z0-9]+/g, ' ').trim();
  return s;
}

function matchCreditCardDoc(rawHint, cardDocs) {
  const target = normalizeCardKey(rawHint);
  if (!target || !cardDocs.length) return null;
  if (['nomina', 'efectivo', 'vales despensa', 'cetes', 'gbm'].includes(target)) return null;

  for (const doc of cardDocs) {
    if (normalizeCardKey(doc.data.name) === target) return doc;
  }
  for (const doc of cardDocs) {
    const nk = normalizeCardKey(doc.data.name);
    if (nk && (target.includes(nk) || nk.includes(target))) return doc;
  }
  const tTokens = target.split(' ').filter((x) => x.length >= 2);
  let best = null;
  let bestScore = 0;
  for (const doc of cardDocs) {
    const cTokens = normalizeCardKey(doc.data.name).split(' ').filter((x) => x.length >= 2);
    if (!cTokens.length) continue;
    const score = cTokens.filter((ct) => tTokens.includes(ct)).length;
    if (score === cTokens.length && score > bestScore) {
      best = doc;
      bestScore = score;
    }
  }
  return best;
}

function daysUntilDayOfMonth(targetDay) {
  const d = Math.max(1, Math.min(31, parseInt(targetDay, 10) || 1));
  const now = new Date();
  const y = now.getFullYear();
  const m = now.getMonth();
  const today = new Date(y, m, now.getDate(), 12, 0, 0);
  const daysThisMonth = new Date(y, m + 1, 0).getDate();
  const c1 = new Date(y, m, Math.min(d, daysThisMonth), 12, 0, 0);
  if (c1.getTime() >= today.getTime()) {
    return Math.round((c1.getTime() - today.getTime()) / 86400000);
  }
  const daysNextMonth = new Date(y, m + 2, 0).getDate();
  const c2 = new Date(y, m + 1, Math.min(d, daysNextMonth), 12, 0, 0);
  return Math.round((c2.getTime() - today.getTime()) / 86400000);
}

async function verifyBearerUser(req) {
  const hdr = String(req.headers.authorization || '');
  if (!hdr.startsWith('Bearer ')) {
    const err = new Error('Sesión requerida. Inicia sesión con tu cuenta de Google.');
    err.status = 401;
    throw err;
  }
  const idToken = hdr.slice(7).trim();
  if (!idToken) {
    const err = new Error('Token vacío.');
    err.status = 401;
    throw err;
  }
  try {
    return await adminAuth.verifyIdToken(idToken);
  } catch (e) {
    const err = new Error('Tu sesión expiró o es inválida. Vuelve a iniciar sesión.');
    err.status = 401;
    throw err;
  }
}

function buildDefaultProfileData(uid, displayName) {
  const now = FieldValue.serverTimestamp();
  return {
    ownerId: uid,
    displayName: String(displayName || '').slice(0, 120),
    currency: 'MXN',
    onboardingCompleted: false,
    accounts: DEFAULT_ACCOUNTS,
    categories: DEFAULT_CATEGORIES,
    investments: [],
    savingsGoals: [
      {
        id: 'goal-emergencia',
        nombre: 'Fondo de emergencia',
        actual: 0,
        meta: 30000,
        nota: 'Respaldo personal'
      }
    ],
    createdAt: now,
    updatedAt: now
  };
}

async function ensureUserProfile(uid, displayName) {
  const ref = adminDb.collection('user_profiles').doc(uid);
  const snap = await ref.get();
  if (snap.exists) {
    return snap.data();
  }
  const initData = buildDefaultProfileData(uid, displayName);
  await ref.set(initData);
  const fresh = await ref.get();
  return fresh.data();
}

async function buildUserSummary(decodedUser, requestedSheetLabel) {
  const uid = decodedUser.uid;
  const profile = await ensureUserProfile(uid, decodedUser.name || '');

  const [cardsSnap, txSnap] = await Promise.all([
    adminDb.collection('credit_cards').where('ownerId', '==', uid).get(),
    adminDb.collection('transactions').where('ownerId', '==', uid).get()
  ]);

  const activeMonthKey = labelToMonthKey(requestedSheetLabel);
  const activeSheetLabel = monthKeyToLabel(activeMonthKey);

  const monthKeysSet = new Set([todayIso().slice(0, 7), activeMonthKey]);
  const allTx = [];
  txSnap.forEach((doc) => {
    const d = doc.data();
    if (d.monthKey) monthKeysSet.add(d.monthKey);
    allTx.push({ id: doc.id, ...d });
  });

  const sortedMonthKeys = Array.from(monthKeysSet).sort((a, b) => b.localeCompare(a));
  const sheetsList = sortedMonthKeys.map(monthKeyToLabel);

  // Filter movements for selected month and sort newest first
  const monthTx = allTx
    .filter((t) => t.monthKey === activeMonthKey)
    .sort((a, b) => {
      if (a.fechaIso !== b.fechaIso) return String(b.fechaIso).localeCompare(String(a.fechaIso));
      const ta = a.createdAt instanceof Timestamp ? a.createdAt.toMillis() : 0;
      const tb = b.createdAt instanceof Timestamp ? b.createdAt.toMillis() : 0;
      return tb - ta;
    });

  // 1. Liquidez (accounts + investments so total liquid wealth is coherent)
  const rawAccounts = Array.isArray(profile.accounts) ? profile.accounts : DEFAULT_ACCOUNTS;
  const liquidezCuentas = rawAccounts.map((a) => ({
    nombre: String(a.name || 'Cuenta'),
    monto: round2(a.balance || 0),
    fecha: isoToDmy(a.updatedAt || todayIso())
  }));

  const rawInvestments = Array.isArray(profile.investments) ? profile.investments : [];
  const todayMid = new Date();
  const invCuentas = rawInvestments.map((inv) => {
    const base = round2(inv.balance || 0);
    const ratePct = round2(inv.annualRatePct || 0);
    const rate = ratePct / 100;
    const baseIso = String(inv.baseDate || todayIso());
    const baseDate = new Date(`${baseIso}T12:00:00`);
    const dias = Number.isNaN(baseDate.getTime())
      ? 0
      : Math.max(0, Math.round((todayMid.getTime() - baseDate.getTime()) / 86400000));
    const dailyRate = rate / 365;
    const saldoHoy = base * Math.pow(1 + dailyRate, dias);
    const ganancia = saldoHoy - base;
    return {
      nombre: String(inv.name || 'Inversión'),
      tasaAnualPct: ratePct,
      saldoBase: base,
      fechaBase: isoToDmy(baseIso),
      diasTranscurridos: dias,
      saldoProyectadoHoy: round2(saldoHoy),
      gananciaAcumulada: round2(ganancia),
      interesDiario: round2(saldoHoy * dailyRate),
      interesMensual: round2(saldoHoy * (rate / 12)),
      interesAnual: round2(saldoHoy * rate),
      proyeccion30d: round2(saldoHoy * Math.pow(1 + dailyRate, 30))
    };
  });

  // Include investment balances in liquidez pills if not already listed as an account
  for (const inv of invCuentas) {
    const exists = liquidezCuentas.some((c) => c.nombre.toLowerCase() === inv.nombre.toLowerCase());
    if (!exists && inv.saldoBase > 0) {
      liquidezCuentas.push({
        nombre: inv.nombre,
        monto: inv.saldoProyectadoHoy,
        fecha: inv.fechaBase
      });
    }
  }
  const liquidezTotal = round2(liquidezCuentas.reduce((s, c) => s + c.monto, 0));

  // 2. Spend by category in selected month
  const spentByCat = {};
  let ingresosMes = 0;
  const movimientos = monthTx.map((t, idx) => {
    const monto = round2(t.monto || 0);
    if (t.tipo === 'ingreso') {
      ingresosMes += monto;
    } else {
      const k = String(t.categoria || 'Otros').trim();
      spentByCat[k] = round2((spentByCat[k] || 0) + monto);
    }
    return {
      id: t.id,
      fila: monthTx.length - idx,
      tipo: t.tipo === 'ingreso' ? 'ingreso' : 'gasto',
      fecha: isoToDmy(t.fechaIso),
      fechaIso: t.fechaIso,
      categoria: t.categoria,
      descripcion: t.descripcion,
      monto,
      metodoPago: t.metodoPago,
      tarjetaAbono: t.tarjetaAbono || ''
    };
  });

  // 3. Presupuesto
  const rawCats = Array.isArray(profile.categories) && profile.categories.length
    ? profile.categories
    : DEFAULT_CATEGORIES;

  let presInicial = 0;
  let presActual = 0;
  const seenCats = new Set();
  const presCats = [];

  for (const c of rawCats) {
    const concepto = String(c.name || '').trim();
    if (!concepto) continue;
    seenCats.add(concepto.toLowerCase());
    const operativo = c.operational !== false
      && !concepto.toLowerCase().includes('tarjeta')
      && !concepto.toLowerCase().includes('inversi');
    const inicial = round2(c.budget || 0);
    const actual = round2(
      Object.keys(spentByCat).reduce((sum, key) => (
        key.toLowerCase() === concepto.toLowerCase() ? sum + spentByCat[key] : sum
      ), 0)
    );
    const restante = round2(inicial - actual);
    const pct = inicial > 0 ? Math.round((actual / inicial) * 1000) / 10 : (actual > 0 ? 100 : 0);
    let status = 'ok';
    if ((inicial > 0 && actual > inicial) || (operativo && inicial > 0 && restante < 0)) {
      status = 'exceeded';
    } else if (inicial > 0 && pct >= 80) {
      status = 'warning';
    }
    if (operativo) {
      presInicial += inicial;
      presActual += actual;
    }
    presCats.push({ concepto, inicial, actual, restante, pct, status, operativo });
  }

  for (const [catName, amt] of Object.entries(spentByCat)) {
    if (!seenCats.has(catName.toLowerCase())) {
      const operativo = !catName.toLowerCase().includes('tarjeta') && !catName.toLowerCase().includes('inversi');
      if (operativo) presActual += amt;
      presCats.push({
        concepto: catName,
        inicial: 0,
        actual: round2(amt),
        restante: round2(-amt),
        pct: 100,
        status: 'ok',
        operativo
      });
    }
  }

  const presRestante = round2(presInicial - presActual);
  const alertas = presCats
    .filter((item) => item.operativo && (item.status === 'exceeded' || item.status === 'warning'))
    .sort((a, b) => (a.status !== b.status ? (a.status === 'exceeded' ? -1 : 1) : a.restante - b.restante));

  // 4. Créditos
  const tarjetas = [];
  let totalDisponible = 0;
  let totalLinea = 0;
  let totalDeuda = 0;
  let totalPagoNoIntereses = 0;
  let totalFuturo = 0;

  cardsSnap.forEach((doc) => {
    const c = doc.data();
    const linea = round2(c.creditLimit || 0);
    const deuda = round2(c.currentDebt || 0);
    const disp = round2(c.availableCredit != null ? c.availableCredit : Math.max(0, linea - deuda));
    const noInt = round2(c.statementDue || 0);
    const fut = round2(c.futureBalance || 0);
    const diaCorte = Math.max(1, Math.min(31, parseInt(c.cutoffDay, 10) || 15));
    const diaPago = Math.max(1, Math.min(31, parseInt(c.paymentDay, 10) || 5));
    const usoPct = linea > 0 ? Math.round((deuda / linea) * 1000) / 10 : 0;

    totalDisponible += disp;
    totalLinea += linea;
    totalDeuda += deuda;
    totalPagoNoIntereses += noInt;
    totalFuturo += fut;

    tarjetas.push({
      id: doc.id,
      nombre: c.name,
      fechaCorte: `Día ${diaCorte}`,
      fechaPago: `Día ${diaPago}`,
      diaCorte,
      diaPago,
      diasParaCorte: daysUntilDayOfMonth(diaCorte),
      diasParaPago: daysUntilDayOfMonth(diaPago),
      saldoDisponible: disp,
      lineaCredito: linea,
      saldoTotal: deuda,
      saldoFecha: noInt,
      saldoFuturo: fut,
      usoPct
    });
  });

  tarjetas.sort((a, b) => {
    const aDue = a.saldoFecha > 0 ? 0 : 1;
    const bDue = b.saldoFecha > 0 ? 0 : 1;
    if (aDue !== bDue) return aDue - bDue;
    return a.diasParaPago - b.diasParaPago;
  });

  // 5. Catálogos dinámicos por usuario
  const catNames = presCats.map((c) => c.concepto);
  if (!catNames.some((x) => x.toLowerCase().includes('tarjeta'))) {
    catNames.push('Tarjetas de Credito');
  }
  const liquidNames = rawAccounts.map((a) => String(a.name || '').trim()).filter(Boolean);
  const cardMethodNames = tarjetas.map((t) => (
    t.nombre.toLowerCase().startsWith('tc ') ? t.nombre : `TC ${t.nombre}`
  ));
  const metodosPago = Array.from(new Set([...liquidNames, ...cardMethodNames]));
  const destinosIngreso = Array.from(new Set([
    ...liquidNames,
    ...invCuentas.map((i) => i.nombre)
  ]));

  const nowFmt = new Intl.DateTimeFormat('es-MX', {
    timeZone: 'America/Mexico_City',
    day: '2-digit', month: '2-digit', year: 'numeric',
    hour: '2-digit', minute: '2-digit', hour12: false
  }).format(new Date()).replace(',', '');

  return {
    ok: true,
    cloudMode: true,
    creditEngineVersion: 3,
    onboardingCompleted: Boolean(profile.onboardingCompleted),
    userProfile: {
      uid,
      displayName: profile.displayName || decodedUser.name || '',
      email: decodedUser.email || ''
    },
    spreadsheetTitle: 'Mis Finanzas',
    activeSheet: activeSheetLabel,
    sheets: sheetsList,
    suggestedCurrentMonth: currentSpanishMonthLabel(),
    hasCurrentMonthSheet: true,
    updatedAt: nowFmt,
    liquidez: {
      total: liquidezTotal,
      cuentas: liquidezCuentas
    },
    presupuesto: {
      inicial: round2(presInicial),
      actual: round2(presActual),
      restante: presRestante,
      pct: presInicial > 0 ? Math.round((presActual / presInicial) * 1000) / 10 : 0,
      categorias: presCats,
      alertas
    },
    creditos: {
      disponible: true,
      totalDisponible: round2(totalDisponible),
      totalLinea: round2(totalLinea),
      totalDeuda: round2(totalDeuda),
      totalPagoNoIntereses: round2(totalPagoNoIntereses),
      totalFuturo: round2(totalFuturo),
      usoGlobalPct: totalLinea > 0 ? Math.round((totalDeuda / totalLinea) * 1000) / 10 : 0,
      tarjetas
    },
    inversiones: {
      totalBase: round2(invCuentas.reduce((s, i) => s + i.saldoBase, 0)),
      totalProyectadoHoy: round2(invCuentas.reduce((s, i) => s + i.saldoProyectadoHoy, 0)),
      totalGananciaAcumulada: round2(invCuentas.reduce((s, i) => s + i.gananciaAcumulada, 0)),
      totalMensualEstimado: round2(invCuentas.reduce((s, i) => s + i.interesMensual, 0)),
      cuentas: invCuentas
    },
    savingsGoals: Array.isArray(profile.savingsGoals) ? profile.savingsGoals : [],
    ingresosMes: round2(ingresosMes),
    movimientos,
    catalogos: {
      categorias: catNames,
      metodosPago: metodosPago.length ? metodosPago : ['Nomina', 'Efectivo'],
      destinosIngreso: destinosIngreso.length ? destinosIngreso : ['Nomina', 'Efectivo']
    },
    appRelease: APP_RELEASE
  };
}

const app = express();
app.use(express.json({ limit: '512kb' }));

app.get('/api/app-version', (_req, res) => {
  res.json({ ok: true, ...APP_RELEASE });
});

app.get('/api/firebase-config', (_req, res) => {
  res.setHeader('Cache-Control', 'no-store');
  res.json({
    apiKey: firebaseConfig.apiKey,
    authDomain: firebaseConfig.authDomain,
    projectId: firebaseConfig.projectId,
    storageBucket: firebaseConfig.storageBucket,
    messagingSenderId: firebaseConfig.messagingSenderId,
    appId: firebaseConfig.appId,
    firestoreDatabaseId: firebaseConfig.firestoreDatabaseId
  });
});

app.post('/api/auth/refresh', async (req, res) => {
  try {
    const refreshToken = String((req.body && req.body.refreshToken) || '').trim();
    if (!refreshToken) {
      res.status(400).json({ ok: false, error: 'refreshToken requerido.' });
      return;
    }
    const endpoint = `https://securetoken.googleapis.com/v1/token?key=${encodeURIComponent(firebaseConfig.apiKey)}`;
    const body = new URLSearchParams({
      grant_type: 'refresh_token',
      refresh_token: refreshToken
    }).toString();
    const upstream = await fetch(endpoint, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/x-www-form-urlencoded',
        'Accept': 'application/json',
        'Referer': 'https://mis-finanzas-931340445349.us-east1.run.app/'
      },
      body
    });
    const data = await upstream.json().catch(() => ({}));
    if (!upstream.ok || !data.id_token) {
      res.status(upstream.status || 401).json({
        ok: false,
        error: 'No se pudo renovar la sesión. Vuelve a iniciar sesión con Google.'
      });
      return;
    }
    res.setHeader('Cache-Control', 'no-store');
    res.json({
      ok: true,
      id_token: data.id_token,
      refresh_token: data.refresh_token || refreshToken,
      expires_in: String(data.expires_in || '3600'),
      user_id: String(data.user_id || '')
    });
  } catch (err) {
    res.status(500).json({ ok: false, error: err.message || String(err) });
  }
});

app.get('/auth/mobile', (_req, res) => {
  res.sendFile(path.join(__dirname, 'public', 'mobile-auth.html'));
});

app.get('/delete-account', (_req, res) => {
  res.sendFile(path.join(__dirname, 'public', 'delete-account.html'));
});

app.post('/api/delete-account', async (req, res) => {
  try {
    const user = await verifyBearerUser(req);
    const uid = user.uid;
    const [cardsSnap, txSnap] = await Promise.all([
      adminDb.collection('credit_cards').where('ownerId', '==', uid).get(),
      adminDb.collection('transactions').where('ownerId', '==', uid).get()
    ]);
    const docsToDelete = [];
    cardsSnap.forEach((d) => docsToDelete.push(d.ref));
    txSnap.forEach((d) => docsToDelete.push(d.ref));
    docsToDelete.push(adminDb.collection('user_profiles').doc(uid));

    for (let i = 0; i < docsToDelete.length; i += 450) {
      const batch = adminDb.batch();
      docsToDelete.slice(i, i + 450).forEach((ref) => batch.delete(ref));
      await batch.commit();
    }
    await adminAuth.deleteUser(uid).catch(() => {});
    res.json({ ok: true, message: 'Cuenta y datos eliminados permanentemente.' });
  } catch (err) {
    res.status(err.status || 500).json({ ok: false, error: err.message || String(err) });
  }
});

app.get('/privacy', (_req, res) => {
  res.type('html').send(`<!DOCTYPE html>
<html lang="es">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>Política de Privacidad · Mis Finanzas</title>
  <style>
    body { margin:0; font-family: system-ui, -apple-system, sans-serif; background:#070C17; color:#F1F5F9; line-height:1.65; padding:32px 20px; }
    main { max-width:740px; margin:0 auto; background:#0F1829; border:1px solid #22314B; border-radius:22px; padding:28px 24px; }
    h1 { margin-top:0; font-size:24px; }
    h2 { font-size:17px; color:#8AA6FF; margin-top:24px; }
    p, li { font-size:14.5px; color:#CBD5E1; }
    a { color:#8AA6FF; }
  </style>
</head>
<body>
  <main>
    <h1>Política de Privacidad — Mis Finanzas</h1>
    <p>Última actualización: Diciembre 2026</p>
    <h2>1. Datos que recopilamos y aislamiento por usuario</h2>
    <p>Mis Finanzas almacena únicamente la información financiera que tú registras voluntariamente (cuentas de liquidez, categorías de presupuesto, tarjetas de crédito, inversiones, metas de ahorro y movimientos), vinculada exclusivamente a tu identificador único de cuenta mediante autenticación con Google. Ningún otro usuario puede consultar ni modificar tus registros.</p>
    <h2>2. Lectura opcional de notificaciones bancarias en Android</h2>
    <p>El permiso de acceso a notificaciones en Android es <strong>100% opcional</strong>. Cuando decides activarlo, el análisis del texto de la notificación ocurre <strong>exclusivamente en memoria local dentro de tu teléfono</strong> para sugerirte el monto y comercio. El contenido crudo de tus notificaciones nunca se envía ni se almacena en nuestros servidores; únicamente se sincroniza el movimiento financiero después de que tú lo revisas y confirmas manualmente.</p>
    <h2>3. Seguridad en el dispositivo y en tránsito</h2>
    <p>Toda la comunicación se transmite cifrada mediante HTTPS/TLS. En Android, tus credenciales y caché sensible se protegen mediante cifrado AES-256 respaldado por el hardware del dispositivo (Android Keystore), con opción de bloqueo biométrico o PIN y protección de pantalla en multitarea.</p>
    <h2>4. Eliminación de tu cuenta y datos</h2>
    <p>Puedes restablecer tus datos desde Ajustes dentro de la aplicación, o eliminar permanentemente tu cuenta y todos tus datos financieros en cualquier momento desde nuestra página pública de eliminación: <a href="/delete-account">Eliminar mi cuenta y datos (/delete-account)</a>.</p>
    <p><a href="/">← Volver a Mis Finanzas</a></p>
  </main>
</body>
</html>`);
});

app.get('/api/summary', async (req, res) => {
  try {
    const user = await verifyBearerUser(req);
    const summary = await buildUserSummary(user, req.query.sheet);
    res.json(summary);
  } catch (err) {
    res.status(err.status || 500).json({ ok: false, error: err.message || String(err) });
  }
});

app.post('/api/action', async (req, res) => {
  try {
    const user = await verifyBearerUser(req);
    const uid = user.uid;
    const payload = req.body || {};
    const action = String(payload.action || 'summary');

    if (action === 'summary' || action === 'createMonth') {
      const targetSheet = payload.monthName || payload.sheet || 'auto';
      const summary = await buildUserSummary(user, targetSheet);
      res.json(summary);
      return;
    }

    const profileRef = adminDb.collection('user_profiles').doc(uid);
    await ensureUserProfile(uid, user.name || '');

    if (action === 'saveOnboarding') {
      const accountsIn = Array.isArray(payload.accounts) ? payload.accounts.slice(0, 20) : DEFAULT_ACCOUNTS;
      const cleanAccounts = accountsIn
        .map((a, idx) => ({
          id: String(a.id || `acc-${idx + 1}`).slice(0, 40),
          name: String(a.name || a.nombre || 'Cuenta').trim().slice(0, 60),
          type: String(a.type || 'debit').slice(0, 20),
          balance: clampAmount(a.balance != null ? a.balance : a.monto),
          updatedAt: todayIso()
        }))
        .filter((a) => a.name.length > 0);

      const catsIn = Array.isArray(payload.categories) ? payload.categories.slice(0, 28) : DEFAULT_CATEGORIES;
      const cleanCats = catsIn
        .map((c) => ({
          name: String(c.name || c.concepto || '').trim().slice(0, 60),
          budget: clampAmount(c.budget != null ? c.budget : c.inicial),
          operational: c.operational !== false
        }))
        .filter((c) => c.name.length > 0);
      if (!cleanCats.some((c) => c.name.toLowerCase().includes('tarjeta'))) {
        cleanCats.push({ name: 'Tarjetas de Credito', budget: 0, operational: false });
      }

      const invIn = Array.isArray(payload.investments) ? payload.investments.slice(0, 20) : [];
      const cleanInv = invIn
        .map((inv, idx) => ({
          id: String(inv.id || `inv-${idx + 1}`).slice(0, 40),
          name: String(inv.name || inv.nombre || '').trim().slice(0, 60),
          balance: clampAmount(inv.balance != null ? inv.balance : inv.saldoBase),
          annualRatePct: Math.min(100, Math.max(0, round2(inv.annualRatePct != null ? inv.annualRatePct : inv.tasaAnualPct))),
          baseDate: todayIso()
        }))
        .filter((inv) => inv.name.length > 0);

      const goalsIn = Array.isArray(payload.savingsGoals) ? payload.savingsGoals.slice(0, 20) : null;

      await adminDb.runTransaction(async (tx) => {
        const pSnap = await tx.get(profileRef);
        const existing = pSnap.exists ? pSnap.data() : buildDefaultProfileData(uid, user.name || '');
        const existingCards = await tx.get(adminDb.collection('credit_cards').where('ownerId', '==', uid));

        const updateObj = {
          ownerId: uid,
          displayName: String(payload.displayName || existing.displayName || user.name || '').slice(0, 120),
          currency: 'MXN',
          onboardingCompleted: true,
          accounts: cleanAccounts.length ? cleanAccounts : DEFAULT_ACCOUNTS,
          categories: cleanCats.length ? cleanCats : DEFAULT_CATEGORIES,
          investments: cleanInv,
          savingsGoals: goalsIn || existing.savingsGoals || [],
          createdAt: existing.createdAt || FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp()
        };
        tx.set(profileRef, updateObj);

        if (Array.isArray(payload.creditCards)) {
          existingCards.forEach((doc) => tx.delete(doc.ref));
          for (const rawCard of payload.creditCards.slice(0, 15)) {
            const name = String(rawCard.name || rawCard.nombre || '').trim().slice(0, 80);
            if (!name) continue;
            const limit = clampAmount(rawCard.creditLimit != null ? rawCard.creditLimit : rawCard.lineaCredito);
            const debt = clampAmount(rawCard.currentDebt != null ? rawCard.currentDebt : rawCard.saldoTotal);
            const avail = rawCard.availableCredit != null
              ? clampAmount(rawCard.availableCredit)
              : Math.max(0, round2(limit - debt));
            const due = clampAmount(rawCard.statementDue != null ? rawCard.statementDue : (rawCard.saldoFecha != null ? rawCard.saldoFecha : debt));
            const cutoffDay = Math.max(1, Math.min(31, parseInt(rawCard.cutoffDay || rawCard.diaCorte, 10) || 15));
            const paymentDay = Math.max(1, Math.min(31, parseInt(rawCard.paymentDay || rawCard.diaPago, 10) || 5));

            const cRef = adminDb.collection('credit_cards').doc();
            tx.set(cRef, {
              ownerId: uid,
              name,
              creditLimit: limit,
              availableCredit: avail,
              currentDebt: debt,
              statementDue: due,
              futureBalance: clampAmount(rawCard.futureBalance || 0),
              cutoffDay,
              paymentDay,
              createdAt: FieldValue.serverTimestamp(),
              updatedAt: FieldValue.serverTimestamp()
            });
          }
        }
      });

      const summary = await buildUserSummary(user, payload.sheet);
      summary.message = 'Configuración inicial guardada correctamente ✓';
      res.json(summary);
      return;
    }

    if (action === 'addExpense' || action === 'creditPayment') {
      const isExplicitPay = action === 'creditPayment';
      const monto = clampAmount(payload.monto);
      if (!(monto > 0)) {
        res.status(400).json({ ok: false, error: 'El monto debe ser mayor a 0.' });
        return;
      }
      const fechaIso = /^\d{4}-\d{2}-\d{2}$/.test(String(payload.fecha || ''))
        ? String(payload.fecha)
        : todayIso();
      const monthKey = monthKeyFromIso(fechaIso);

      let resultMsg = 'Movimiento guardado ✓';

      await adminDb.runTransaction(async (tx) => {
        const pSnap = await tx.get(profileRef);
        const profile = pSnap.data();
        const cardsSnap = await tx.get(adminDb.collection('credit_cards').where('ownerId', '==', uid));
        const cardDocs = [];
        cardsSnap.forEach((d) => cardDocs.push({ ref: d.ref, id: d.id, data: d.data() }));

        const accounts = Array.isArray(profile.accounts) ? profile.accounts.map((a) => ({ ...a })) : [];

        if (isExplicitPay) {
          const tarjetaHint = String(payload.tarjeta || payload.card || '').trim();
          const origen = String(payload.origen || 'Nomina').trim();
          const targetCard = matchCreditCardDoc(tarjetaHint, cardDocs);

          if (targetCard) {
            const c = targetCard.data;
            const limit = round2(c.creditLimit || 0);
            const newDebt = Math.max(0, round2((c.currentDebt || 0) - monto));
            const newAvail = limit > 0
              ? Math.min(limit, Math.max(0, round2((c.availableCredit || 0) + monto)))
              : Math.max(0, round2((c.availableCredit || 0) + monto));
            const newDue = (c.statementDue || 0) > 0
              ? Math.max(0, round2((c.statementDue || 0) - monto))
              : 0;
            tx.update(targetCard.ref, {
              currentDebt: newDebt,
              availableCredit: newAvail,
              statementDue: newDue,
              updatedAt: FieldValue.serverTimestamp()
            });
          }

          if (origen.toLowerCase() !== 'directo') {
            const acc = accounts.find((a) => normalizeCardKey(a.name) === normalizeCardKey(origen));
            if (acc) {
              acc.balance = Math.max(0, round2((acc.balance || 0) - monto));
              acc.updatedAt = fechaIso;
              tx.update(profileRef, { accounts, updatedAt: FieldValue.serverTimestamp() });
            }
            const cardLabel = targetCard ? targetCard.data.name : tarjetaHint;
            const desc = String(payload.descripcion || `Pago TC ${cardLabel}`).trim().slice(0, 200);
            const txRef = adminDb.collection('transactions').doc();
            tx.set(txRef, {
              ownerId: uid,
              tipo: 'gasto',
              monto,
              categoria: 'Tarjetas de Credito',
              descripcion: desc || 'Pago de tarjeta',
              metodoPago: origen.slice(0, 80),
              tarjetaAbono: String(cardLabel || '').slice(0, 80),
              fechaIso,
              monthKey,
              createdAt: FieldValue.serverTimestamp()
            });
            resultMsg = `Pago aplicado a ${cardLabel} desde ${origen} ✓`;
          } else {
            resultMsg = `Abono aplicado a ${targetCard ? targetCard.data.name : tarjetaHint} ✓`;
          }
          return;
        }

        // Standard addExpense (liquid purchase, credit card purchase, or card payment via category)
        const categoria = String(payload.categoria || 'Comida').trim().slice(0, 80);
        const metodoPago = String(payload.metodoPago || 'Efectivo').trim().slice(0, 80);
        const descripcion = String(payload.descripcion || categoria).trim().slice(0, 200);
        const abonoHint = String(payload.tarjetaAbono || '').trim();

        const purchaseCard = matchCreditCardDoc(metodoPago, cardDocs);
        const isCardPayCategory = abonoHint.length > 0
          || normalizeCardKey(categoria).includes('tarjeta')
          || normalizeCardKey(categoria).includes('credito');

        let recordedTargetCard = '';

        if (purchaseCard && !isCardPayCategory) {
          const c = purchaseCard.data;
          const newDebt = clampAmount((c.currentDebt || 0) + monto);
          const newAvail = Math.max(0, round2((c.availableCredit || 0) - monto));
          tx.update(purchaseCard.ref, {
            currentDebt: newDebt,
            availableCredit: newAvail,
            updatedAt: FieldValue.serverTimestamp()
          });
          resultMsg = `Compra registrada en ${c.name} ✓`;
        } else {
          // Subtract from liquid account if matching
          const acc = accounts.find((a) => normalizeCardKey(a.name) === normalizeCardKey(metodoPago));
          if (acc) {
            acc.balance = Math.max(0, round2((acc.balance || 0) - monto));
            acc.updatedAt = fechaIso;
            tx.update(profileRef, { accounts, updatedAt: FieldValue.serverTimestamp() });
          }
          if (isCardPayCategory) {
            const paidCard = matchCreditCardDoc(abonoHint || descripcion, cardDocs);
            if (paidCard) {
              const c = paidCard.data;
              recordedTargetCard = c.name;
              const limit = round2(c.creditLimit || 0);
              const newDebt = Math.max(0, round2((c.currentDebt || 0) - monto));
              const newAvail = limit > 0
                ? Math.min(limit, Math.max(0, round2((c.availableCredit || 0) + monto)))
                : Math.max(0, round2((c.availableCredit || 0) + monto));
              const newDue = (c.statementDue || 0) > 0
                ? Math.max(0, round2((c.statementDue || 0) - monto))
                : 0;
              tx.update(paidCard.ref, {
                currentDebt: newDebt,
                availableCredit: newAvail,
                statementDue: newDue,
                updatedAt: FieldValue.serverTimestamp()
              });
              resultMsg = `Pago a ${c.name} descontado de ${metodoPago} ✓`;
            }
          }
        }

        const txRef = adminDb.collection('transactions').doc();
        tx.set(txRef, {
          ownerId: uid,
          tipo: 'gasto',
          monto,
          categoria,
          descripcion,
          metodoPago,
          tarjetaAbono: recordedTargetCard.slice(0, 80),
          fechaIso,
          monthKey,
          createdAt: FieldValue.serverTimestamp()
        });
      });

      const summary = await buildUserSummary(user, payload.sheet || monthKeyToLabel(monthKey));
      summary.message = resultMsg;
      res.json(summary);
      return;
    }

    if (action === 'addIncome') {
      const monto = clampAmount(payload.monto);
      if (!(monto > 0)) {
        res.status(400).json({ ok: false, error: 'El monto del ingreso debe ser mayor a 0.' });
        return;
      }
      const concepto = String(payload.concepto || payload.descripcion || 'Ingreso').trim().slice(0, 200);
      const destino = String(payload.destino || payload.metodoPago || 'Nomina').trim().slice(0, 80);
      const fechaIso = /^\d{4}-\d{2}-\d{2}$/.test(String(payload.fecha || ''))
        ? String(payload.fecha)
        : todayIso();
      const monthKey = monthKeyFromIso(fechaIso);

      await adminDb.runTransaction(async (tx) => {
        const pSnap = await tx.get(profileRef);
        const profile = pSnap.data();
        const accounts = Array.isArray(profile.accounts) ? profile.accounts.map((a) => ({ ...a })) : [];
        const investments = Array.isArray(profile.investments) ? profile.investments.map((i) => ({ ...i })) : [];

        const acc = accounts.find((a) => normalizeCardKey(a.name) === normalizeCardKey(destino));
        if (acc) {
          acc.balance = clampAmount((acc.balance || 0) + monto);
          acc.updatedAt = fechaIso;
        } else {
          const inv = investments.find((i) => normalizeCardKey(i.name) === normalizeCardKey(destino));
          if (inv) {
            inv.balance = clampAmount((inv.balance || 0) + monto);
            inv.baseDate = fechaIso;
          } else if (accounts.length < 20) {
            accounts.push({
              id: `acc-${Date.now()}`,
              name: destino,
              type: 'debit',
              balance: monto,
              updatedAt: fechaIso
            });
          }
        }
        tx.update(profileRef, { accounts, investments, updatedAt: FieldValue.serverTimestamp() });

        const txRef = adminDb.collection('transactions').doc();
        tx.set(txRef, {
          ownerId: uid,
          tipo: 'ingreso',
          monto,
          categoria: 'Ingreso',
          descripcion: concepto,
          metodoPago: destino,
          tarjetaAbono: '',
          fechaIso,
          monthKey,
          createdAt: FieldValue.serverTimestamp()
        });
      });

      const summary = await buildUserSummary(user, payload.sheet || monthKeyToLabel(monthKey));
      summary.message = `Ingreso sumado a ${destino} ✓`;
      res.json(summary);
      return;
    }

    if (action === 'updateInvestment') {
      const cuenta = String(payload.cuenta || payload.name || '').trim().slice(0, 60);
      const monto = clampAmount(payload.monto != null ? payload.monto : payload.balance);
      const rate = payload.annualRatePct != null ? Math.min(100, Math.max(0, round2(payload.annualRatePct))) : null;
      if (!cuenta) {
        res.status(400).json({ ok: false, error: 'Nombre de inversión inválido.' });
        return;
      }
      await adminDb.runTransaction(async (tx) => {
        const pSnap = await tx.get(profileRef);
        const profile = pSnap.data();
        const investments = Array.isArray(profile.investments) ? profile.investments.map((i) => ({ ...i })) : [];
        const found = investments.find((i) => i.name.toLowerCase() === cuenta.toLowerCase());
        if (found) {
          found.balance = monto;
          if (rate != null) found.annualRatePct = rate;
          found.baseDate = todayIso();
        } else if (investments.length < 20) {
          investments.push({
            id: `inv-${Date.now()}`,
            name: cuenta,
            balance: monto,
            annualRatePct: rate != null ? rate : 9.5,
            baseDate: todayIso()
          });
        }
        tx.update(profileRef, { investments, updatedAt: FieldValue.serverTimestamp() });
      });
      const summary = await buildUserSummary(user, payload.sheet);
      summary.message = `${cuenta} actualizado ✓`;
      res.json(summary);
      return;
    }

    if (action === 'saveSavingsGoals') {
      const goals = Array.isArray(payload.goals) ? payload.goals.slice(0, 20) : [];
      await profileRef.update({
        savingsGoals: goals,
        updatedAt: FieldValue.serverTimestamp()
      });
      const summary = await buildUserSummary(user, payload.sheet);
      summary.message = 'Metas de ahorro sincronizadas ✓';
      res.json(summary);
      return;
    }

    if (action === 'upsertCreditCard') {
      const name = String(payload.name || payload.nombre || '').trim().slice(0, 80);
      if (!name) {
        res.status(400).json({ ok: false, error: 'Ingresa el nombre de la tarjeta.' });
        return;
      }
      const limit = clampAmount(payload.creditLimit != null ? payload.creditLimit : payload.lineaCredito);
      const debt = clampAmount(payload.currentDebt != null ? payload.currentDebt : payload.saldoTotal);
      const avail = payload.availableCredit != null ? clampAmount(payload.availableCredit) : Math.max(0, round2(limit - debt));
      const due = clampAmount(payload.statementDue != null ? payload.statementDue : debt);
      const cutoffDay = Math.max(1, Math.min(31, parseInt(payload.cutoffDay || 15, 10) || 15));
      const paymentDay = Math.max(1, Math.min(31, parseInt(payload.paymentDay || 5, 10) || 5));

      const cardId = payload.id ? String(payload.id) : null;
      if (cardId) {
        const ref = adminDb.collection('credit_cards').doc(cardId);
        const snap = await ref.get();
        if (snap.exists && snap.data().ownerId === uid) {
          await ref.update({
            name,
            creditLimit: limit,
            availableCredit: avail,
            currentDebt: debt,
            statementDue: due,
            cutoffDay,
            paymentDay,
            updatedAt: FieldValue.serverTimestamp()
          });
        }
      } else {
        await adminDb.collection('credit_cards').add({
          ownerId: uid,
          name,
          creditLimit: limit,
          availableCredit: avail,
          currentDebt: debt,
          statementDue: due,
          futureBalance: 0,
          cutoffDay,
          paymentDay,
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp()
        });
      }
      const summary = await buildUserSummary(user, payload.sheet);
      summary.message = `Tarjeta ${name} guardada ✓`;
      res.json(summary);
      return;
    }

    if (action === 'resetAccount') {
      const [cardsSnap, txSnap] = await Promise.all([
        adminDb.collection('credit_cards').where('ownerId', '==', uid).get(),
        adminDb.collection('transactions').where('ownerId', '==', uid).get()
      ]);
      const batch = adminDb.batch();
      cardsSnap.forEach((d) => batch.delete(d.ref));
      txSnap.forEach((d) => batch.delete(d.ref));
      batch.delete(profileRef);
      await batch.commit();
      const summary = await buildUserSummary(user, 'auto');
      summary.message = 'Tus datos fueron restablecidos.';
      res.json(summary);
      return;
    }

    res.status(400).json({ ok: false, error: `Acción no reconocida: ${action}` });
  } catch (err) {
    res.status(err.status || 500).json({ ok: false, error: err.message || String(err) });
  }
});

app.use(express.static(path.join(__dirname, 'public')));

app.get('*', (_req, res) => {
  res.sendFile(path.join(__dirname, 'public', 'index.html'));
});

const port = Number(process.env.PORT) || 8080;
const host = process.env.K_SERVICE ? '0.0.0.0' : '127.0.0.1';
app.listen(port, host, () => {
  console.log(`Mis Finanzas listening at http://localhost:${port}`);
});
