import { initializeApp } from 'firebase/app';
import {
  getAuth,
  GoogleAuthProvider,
  signInWithPopup,
  signOut,
  onAuthStateChanged
} from 'firebase/auth';
import {
  getFirestore,
  doc,
  collection,
  query,
  where,
  onSnapshot,
  setDoc,
  addDoc,
  serverTimestamp
} from 'firebase/firestore';
// Normalize 127.0.0.1 -> localhost so Firebase Auth authorized domain matches
const standaloneUrl = new URL(window.location.href);
if (standaloneUrl.hostname === '127.0.0.1') {
  standaloneUrl.hostname = 'localhost';
  window.location.replace(standaloneUrl.toString());
}

let app = null;
let auth = null;
let db = null;

const OperationType = {
  CREATE: 'create',
  UPDATE: 'update',
  DELETE: 'delete',
  LIST: 'list',
  GET: 'get',
  WRITE: 'write'
};

function handleFirestoreError(error, operationType, pathStr) {
  const u = auth ? auth.currentUser : null;
  const errInfo = {
    error: error instanceof Error ? error.message : String(error),
    operationType,
    path: pathStr,
    authInfo: {
      userId: u ? u.uid : null,
      email: u ? u.email : null,
      emailVerified: u ? u.emailVerified : null,
      isAnonymous: u ? u.isAnonymous : null,
      tenantId: u ? u.tenantId : null,
      providerInfo: u && u.providerData
        ? u.providerData.map((p) => ({ providerId: p.providerId, email: p.email }))
        : []
    }
  };
  console.error('Firestore Error: ', JSON.stringify(errInfo));
  showToast('Permisos o conexión: revisa tu sesión e intenta de nuevo.');
  throw new Error(JSON.stringify(errInfo));
}

function showToast(msg) {
  const el = document.getElementById('toast');
  if (!el) return;
  el.textContent = msg;
  el.classList.add('show');
  clearTimeout(window.__toastTimer);
  window.__toastTimer = setTimeout(() => el.classList.remove('show'), 3200);
}

function showBrowserFallbackLink() {
  const box = document.getElementById('openBrowserFallback');
  if (!box) return;
  const link = box.querySelector('a');
  if (link) link.href = standaloneUrl.toString();
  box.hidden = false;
}

if (window.self !== window.top) {
  showBrowserFallbackLink();
}

async function ensureSignedIn() {
  if (auth.currentUser) return auth.currentUser;
  try {
    const res = await signInWithPopup(auth, new GoogleAuthProvider());
    return res.user;
  } catch (err) {
    const code = (err && err.code) || '';
    if (
      code === 'auth/popup-blocked' ||
      code === 'auth/popup-closed-by-user' ||
      code === 'auth/cancelled-popup-request' ||
      code === 'auth/unauthorized-domain'
    ) {
      showBrowserFallbackLink();
    }
    showToast('Inicia sesión con Google para guardar tus finanzas.');
    throw err;
  }
}

function initMobileAuthBridge() {
  const btn = document.getElementById('btnMobileSignIn');
  const statusEl = document.getElementById('mobileAuthStatus');
  const returnWrap = document.getElementById('mobileReturnWrap');
  const btnReturnApp = document.getElementById('btnReturnApp');
  const btnFallbackScheme = document.getElementById('btnFallbackScheme');

  const params = new URLSearchParams(window.location.search);
  const stateNonce = params.get('state') || '';

  async function completeMobileBridge(user) {
    const idToken = await user.getIdToken(true);
    const refreshToken = user.refreshToken || (user.stsTokenManager && user.stsTokenManager.refreshToken) || '';
    const q = new URLSearchParams({
      state: stateNonce,
      uid: user.uid,
      email: user.email || '',
      name: user.displayName || '',
      idToken,
      refreshToken,
      portalUrl: window.location.origin
    }).toString();

    const intentUri = `intent://auth-callback?${q}#Intent;scheme=misfinanzas;package=com.finanzas.widget;end`;
    const customSchemeUri = `misfinanzas://auth-callback?${q}`;

    statusEl.textContent = `Sesión iniciada como ${user.email || user.displayName}. Regresando a la app...`;
    if (returnWrap) returnWrap.hidden = false;
    if (btnReturnApp) btnReturnApp.href = intentUri;
    if (btnFallbackScheme) btnFallbackScheme.href = customSchemeUri;

    window.location.href = intentUri;
  }

  if (btn) {
    btn.addEventListener('click', async () => {
      try {
        statusEl.textContent = 'Abriendo acceso seguro con Google...';
        const user = await ensureSignedIn();
        await completeMobileBridge(user);
      } catch (_e) {
        statusEl.textContent = 'No se completó el inicio de sesión. Intenta nuevamente.';
      }
    });
  }
}

function initDeleteAccountPage() {
  const statusEl = document.getElementById('delStatus');
  const btnSign = document.getElementById('btnDelSignIn');
  const btnConfirm = document.getElementById('btnDelConfirm');
  const doneBox = document.getElementById('delDoneBox');

  onAuthStateChanged(auth, (user) => {
    if (user) {
      if (statusEl) {
        statusEl.textContent = `Cuenta verificada: ${user.email || user.displayName || user.uid}. Esta acción es irreversible.`;
      }
      if (btnSign) btnSign.hidden = true;
      if (btnConfirm) btnConfirm.hidden = false;
    } else {
      if (btnSign) btnSign.hidden = false;
      if (btnConfirm) btnConfirm.hidden = true;
    }
  });

  if (btnSign) {
    btnSign.addEventListener('click', async () => {
      try {
        await ensureSignedIn();
      } catch (_e) {
        if (statusEl) statusEl.textContent = 'No se pudo verificar la sesión. Intenta nuevamente.';
      }
    });
  }

  if (btnConfirm) {
    btnConfirm.addEventListener('click', async () => {
      const u = auth.currentUser;
      if (!u) return;
      if (!window.confirm('¿Confirmas que deseas eliminar permanentemente tu cuenta de Mis Finanzas y todos tus datos financieros? Esta acción no se puede deshacer.')) {
        return;
      }
      btnConfirm.disabled = true;
      btnConfirm.textContent = 'Eliminando cuenta y datos...';
      try {
        const token = await u.getIdToken(true);
        const resp = await fetch('/api/delete-account', {
          method: 'POST',
          headers: {
            'Authorization': `Bearer ${token}`,
            'Content-Type': 'application/json'
          },
          body: '{}'
        });
        const data = await resp.json().catch(() => ({}));
        if (!resp.ok || !data.ok) {
          throw new Error(data.error || `Error (${resp.status})`);
        }
        await signOut(auth).catch(() => {});
        if (btnConfirm) btnConfirm.hidden = true;
        if (btnSign) btnSign.hidden = true;
        if (statusEl) statusEl.textContent = 'Cuenta eliminada correctamente.';
        if (doneBox) doneBox.hidden = false;
      } catch (err) {
        btnConfirm.disabled = false;
        btnConfirm.textContent = '2. Eliminar permanentemente mi cuenta y todos mis datos';
        if (statusEl) statusEl.textContent = `Error al eliminar: ${err.message || err}`;
      }
    });
  }
}

async function bootApp() {
  const res = await fetch('/api/firebase-config', { cache: 'no-store' });
  if (!res.ok) {
    throw new Error(`No se pudo cargar la configuración (${res.status})`);
  }
  const firebaseConfig = await res.json();
  app = initializeApp(firebaseConfig);
  auth = getAuth(app);
  db = getFirestore(app, firebaseConfig.firestoreDatabaseId);

  if (window.MIS_FINANZAS_MOBILE_AUTH) {
    initMobileAuthBridge();
  } else if (window.MIS_FINANZAS_DELETE_ACCOUNT) {
    initDeleteAccountPage();
  } else {
    initMainPortal();
  }
}

bootApp().catch((err) => {
  console.error('Error iniciando portal:', err);
  showToast('No se pudo conectar al servidor. Recarga la página.');
});

function initMainPortal() {
  const fmt = (n) =>
    new Intl.NumberFormat('es-MX', { style: 'currency', currency: 'MXN' }).format(Number(n) || 0);

  let currentUser = null;
  let unsubProfile = null;
  let unsubCards = null;
  let unsubTx = null;

  let profileDoc = null;
  let cardsList = [];
  let txList = [];
  let wizardStep = 1;

  // Draft state for the 5-step new-user Onboarding Wizard
  const wizardDraft = {
    accounts: [
      { id: 'acc-nomina', name: 'Nomina', type: 'debit', balance: 12000 },
      { id: 'acc-efectivo', name: 'Efectivo', type: 'cash', balance: 1500 }
    ],
    categories: [
      { name: 'Comida', budget: 5000, operational: true },
      { name: 'Servicios', budget: 3000, operational: true },
      { name: 'Gasolina', budget: 1800, operational: true },
      { name: 'Hogar y Familia', budget: 3500, operational: true },
      { name: 'Entretenimiento', budget: 1200, operational: true },
      { name: 'Salud', budget: 800, operational: true }
    ],
    hasCards: false,
    cards: [
      { name: 'Banorte Clásica', creditLimit: 25000, currentDebt: 0, statementDue: 0, cutoffDay: 15, paymentDay: 5 }
    ],
    hasInvestments: false,
    investments: [
      { name: 'Cetes', balance: 5000, annualRatePct: 9.5 }
    ]
  };

  // Theme handling (Norte Dark / Light)
  const savedTheme = localStorage.getItem('norte_theme') || 'dark';
  document.documentElement.setAttribute('data-theme', savedTheme);
  const btnTheme = document.getElementById('btnTheme');
  if (btnTheme) {
    btnTheme.addEventListener('click', () => {
      const cur = document.documentElement.getAttribute('data-theme') === 'light' ? 'dark' : 'light';
      document.documentElement.setAttribute('data-theme', cur);
      localStorage.setItem('norte_theme', cur);
    });
  }

  // Auth buttons
  const btnSignIn = document.getElementById('btnSignIn');
  const btnSignOut = document.getElementById('btnSignOut');
  const userChip = document.getElementById('userChip');
  const btnOpenWizard = document.getElementById('btnOpenWizard');

  if (btnSignIn) {
    btnSignIn.addEventListener('click', () => ensureSignedIn().catch(() => {}));
  }
  if (btnSignOut) {
    btnSignOut.addEventListener('click', async () => {
      await signOut(auth);
      showToast('Sesión cerrada');
    });
  }
  if (btnOpenWizard) {
    btnOpenWizard.addEventListener('click', () => {
      wizardStep = 1;
      document.getElementById('wizardSection').hidden = false;
      renderWizard();
      document.getElementById('wizardSection').scrollIntoView({ behavior: 'smooth' });
    });
  }

  function cleanupListeners() {
    if (unsubProfile) { unsubProfile(); unsubProfile = null; }
    if (unsubCards) { unsubCards(); unsubCards = null; }
    if (unsubTx) { unsubTx(); unsubTx = null; }
  }

  onAuthStateChanged(auth, (user) => {
    cleanupListeners();
    currentUser = user;

    if (btnSignIn) btnSignIn.hidden = Boolean(user);
    if (btnSignOut) btnSignOut.hidden = !user;
    if (userChip) {
      userChip.hidden = !user;
      userChip.textContent = user ? (user.displayName || user.email || 'Mi cuenta') : '';
    }

    if (!user) {
      profileDoc = null;
      cardsList = [];
      txList = [];
      renderDashboard();
      renderWizard();
      return;
    }

    // Scoped realtime Firestore listeners (strictly ownerId == user.uid)
    unsubProfile = onSnapshot(
      doc(db, 'user_profiles', user.uid),
      (snap) => {
        profileDoc = snap.exists() ? snap.data() : null;
        const wizSec = document.getElementById('wizardSection');
        if (wizSec) {
          wizSec.hidden = Boolean(profileDoc && profileDoc.onboardingCompleted);
        }
        renderDashboard();
      },
      (err) => handleFirestoreError(err, OperationType.GET, `user_profiles/${user.uid}`)
    );

    unsubCards = onSnapshot(
      query(collection(db, 'credit_cards'), where('ownerId', '==', user.uid)),
      (snap) => {
        cardsList = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
        renderDashboard();
      },
      (err) => handleFirestoreError(err, OperationType.LIST, 'credit_cards')
    );

    unsubTx = onSnapshot(
      query(collection(db, 'transactions'), where('ownerId', '==', user.uid)),
      (snap) => {
        txList = snap.docs
          .map((d) => ({ id: d.id, ...d.data() }))
          .sort((a, b) => String(b.fechaIso || '').localeCompare(String(a.fechaIso || '')));
        renderDashboard();
      },
      (err) => handleFirestoreError(err, OperationType.LIST, 'transactions')
    );
  });

  // Render 5-Step Onboarding Wizard
  function renderWizard() {
    const host = document.getElementById('wizardBody');
    const stepIndicator = document.getElementById('wizardStepLabel');
    if (!host) return;
    if (stepIndicator) stepIndicator.textContent = `Paso ${wizardStep} de 5`;

    if (wizardStep === 1) {
      host.innerHTML = `
        <h3 class="wiz-title">1. ¿Con qué liquidez cuentas hoy?</h3>
        <p class="wiz-sub">Define tus cuentas disponibles (nómina, banco, efectivo o vales) y su saldo inicial.</p>
        <div class="wiz-list">
          ${wizardDraft.accounts.map((a, i) => `
            <div class="wiz-row">
              <input class="inp" data-acc-name="${i}" value="${escapeHtml(a.name)}" placeholder="Nombre cuenta" />
              <input class="inp tnum" type="number" step="0.01" min="0" data-acc-bal="${i}" value="${a.balance}" placeholder="Saldo MXN" />
              ${wizardDraft.accounts.length > 1 ? `<button type="button" class="btn-ghost" data-acc-del="${i}">✕</button>` : ''}
            </div>
          `).join('')}
        </div>
        <button type="button" id="btnAddAcc" class="btn-sec mt-2">+ Agregar otra cuenta</button>
      `;
      host.querySelectorAll('[data-acc-name]').forEach((el) => {
        el.addEventListener('input', (e) => { wizardDraft.accounts[+el.dataset.accName].name = e.target.value; });
      });
      host.querySelectorAll('[data-acc-bal]').forEach((el) => {
        el.addEventListener('input', (e) => { wizardDraft.accounts[+el.dataset.accBal].balance = Math.max(0, parseFloat(e.target.value) || 0); });
      });
      host.querySelectorAll('[data-acc-del]').forEach((el) => {
        el.addEventListener('click', () => { wizardDraft.accounts.splice(+el.dataset.accDel, 1); renderWizard(); });
      });
      document.getElementById('btnAddAcc')?.addEventListener('click', () => {
        if (wizardDraft.accounts.length < 15) {
          wizardDraft.accounts.push({ id: `acc-${Date.now()}`, name: 'Nueva cuenta', type: 'debit', balance: 0 });
          renderWizard();
        }
      });
    } else if (wizardStep === 2) {
      host.innerHTML = `
        <h3 class="wiz-title">2. Tus categorías y presupuesto mensual</h3>
        <p class="wiz-sub">Ajusta cuánto planeas destinar al mes en cada categoría o agrega las tuyas.</p>
        <div class="wiz-list">
          ${wizardDraft.categories.map((c, i) => `
            <div class="wiz-row">
              <input class="inp" data-cat-name="${i}" value="${escapeHtml(c.name)}" placeholder="Categoría" />
              <input class="inp tnum" type="number" step="50" min="0" data-cat-bud="${i}" value="${c.budget}" placeholder="Presupuesto mensual" />
              ${wizardDraft.categories.length > 1 ? `<button type="button" class="btn-ghost" data-cat-del="${i}">✕</button>` : ''}
            </div>
          `).join('')}
        </div>
        <button type="button" id="btnAddCat" class="btn-sec mt-2">+ Nueva categoría</button>
      `;
      host.querySelectorAll('[data-cat-name]').forEach((el) => {
        el.addEventListener('input', (e) => { wizardDraft.categories[+el.dataset.catName].name = e.target.value; });
      });
      host.querySelectorAll('[data-cat-bud]').forEach((el) => {
        el.addEventListener('input', (e) => { wizardDraft.categories[+el.dataset.catBud].budget = Math.max(0, parseFloat(e.target.value) || 0); });
      });
      host.querySelectorAll('[data-cat-del]').forEach((el) => {
        el.addEventListener('click', () => { wizardDraft.categories.splice(+el.dataset.catDel, 1); renderWizard(); });
      });
      document.getElementById('btnAddCat')?.addEventListener('click', () => {
        if (wizardDraft.categories.length < 25) {
          wizardDraft.categories.push({ name: 'Categoría', budget: 1000, operational: true });
          renderWizard();
        }
      });
    } else if (wizardStep === 3) {
      host.innerHTML = `
        <h3 class="wiz-title">3. ¿Manejas tarjetas de crédito?</h3>
        <p class="wiz-sub">Lleva control automático de tu crédito disponible, saldo final y días de corte y pago.</p>
        <div class="seg-row">
          <button type="button" id="tcNo" class="chip ${!wizardDraft.hasCards ? 'active' : ''}">No uso por ahora</button>
          <button type="button" id="tcYes" class="chip ${wizardDraft.hasCards ? 'active' : ''}">Sí, agregar mis tarjetas</button>
        </div>
        ${wizardDraft.hasCards ? `
          <div class="wiz-list mt-3">
            ${wizardDraft.cards.map((c, i) => `
              <div class="sub-card">
                <div class="wiz-row">
                  <input class="inp" data-tc-name="${i}" value="${escapeHtml(c.name)}" placeholder="Ej. Banorte Clásica, Nu, AMEX" />
                  <button type="button" class="btn-ghost" data-tc-del="${i}">✕</button>
                </div>
                <div class="grid-2 mt-2">
                  <label class="f-lbl">Límite de crédito<input class="inp tnum" type="number" min="0" data-tc-lim="${i}" value="${c.creditLimit}" /></label>
                  <label class="f-lbl">Deuda actual (Saldo final)<input class="inp tnum" type="number" min="0" data-tc-debt="${i}" value="${c.currentDebt}" /></label>
                  <label class="f-lbl">Día de corte (1-31)<input class="inp tnum" type="number" min="1" max="31" data-tc-cut="${i}" value="${c.cutoffDay}" /></label>
                  <label class="f-lbl">Día límite pago (1-31)<input class="inp tnum" type="number" min="1" max="31" data-tc-pay="${i}" value="${c.paymentDay}" /></label>
                </div>
              </div>
            `).join('')}
          </div>
          <button type="button" id="btnAddTc" class="btn-sec mt-2">+ Otra tarjeta</button>
        ` : ''}
      `;
      document.getElementById('tcNo')?.addEventListener('click', () => { wizardDraft.hasCards = false; renderWizard(); });
      document.getElementById('tcYes')?.addEventListener('click', () => {
        wizardDraft.hasCards = true;
        if (!wizardDraft.cards.length) {
          wizardDraft.cards.push({ name: 'Mi Tarjeta', creditLimit: 20000, currentDebt: 0, statementDue: 0, cutoffDay: 15, paymentDay: 5 });
        }
        renderWizard();
      });
      host.querySelectorAll('[data-tc-name]').forEach((el) => el.addEventListener('input', (e) => { wizardDraft.cards[+el.dataset.tcName].name = e.target.value; }));
      host.querySelectorAll('[data-tc-lim]').forEach((el) => el.addEventListener('input', (e) => { wizardDraft.cards[+el.dataset.tcLim].creditLimit = Math.max(0, parseFloat(e.target.value) || 0); }));
      host.querySelectorAll('[data-tc-debt]').forEach((el) => el.addEventListener('input', (e) => {
        const v = Math.max(0, parseFloat(e.target.value) || 0);
        wizardDraft.cards[+el.dataset.tcDebt].currentDebt = v;
        wizardDraft.cards[+el.dataset.tcDebt].statementDue = v;
      }));
      host.querySelectorAll('[data-tc-cut]').forEach((el) => el.addEventListener('input', (e) => { wizardDraft.cards[+el.dataset.tcCut].cutoffDay = Math.min(31, Math.max(1, parseInt(e.target.value, 10) || 15)); }));
      host.querySelectorAll('[data-tc-pay]').forEach((el) => el.addEventListener('input', (e) => { wizardDraft.cards[+el.dataset.tcPay].paymentDay = Math.min(31, Math.max(1, parseInt(e.target.value, 10) || 5)); }));
      host.querySelectorAll('[data-tc-del]').forEach((el) => el.addEventListener('click', () => { wizardDraft.cards.splice(+el.dataset.tcDel, 1); renderWizard(); }));
      document.getElementById('btnAddTc')?.addEventListener('click', () => {
        wizardDraft.cards.push({ name: 'Tarjeta adicional', creditLimit: 15000, currentDebt: 0, statementDue: 0, cutoffDay: 20, paymentDay: 10 });
        renderWizard();
      });
    } else if (wizardStep === 4) {
      host.innerHTML = `
        <h3 class="wiz-title">4. ¿Cuentas con inversiones o ahorro con rendimiento?</h3>
        <p class="wiz-sub">Calcula tu interés diario y mensual proyectado (ej. Cetes, GBM, Cajita Nu, Mercado Pago).</p>
        <div class="seg-row">
          <button type="button" id="invNo" class="chip ${!wizardDraft.hasInvestments ? 'active' : ''}">No por ahora</button>
          <button type="button" id="invYes" class="chip ${wizardDraft.hasInvestments ? 'active' : ''}">Sí, tengo inversiones</button>
        </div>
        ${wizardDraft.hasInvestments ? `
          <div class="wiz-list mt-3">
            ${wizardDraft.investments.map((inv, i) => `
              <div class="wiz-row">
                <input class="inp" data-inv-name="${i}" value="${escapeHtml(inv.name)}" placeholder="Instrumento (Cetes, Nu...)" />
                <input class="inp tnum" type="number" min="0" data-inv-bal="${i}" value="${inv.balance}" placeholder="Saldo MXN" />
                <input class="inp tnum" style="max-width:110px" type="number" step="0.1" min="0" max="100" data-inv-rate="${i}" value="${inv.annualRatePct}" placeholder="% anual" />
                <button type="button" class="btn-ghost" data-inv-del="${i}">✕</button>
              </div>
            `).join('')}
          </div>
          <button type="button" id="btnAddInv" class="btn-sec mt-2">+ Otro instrumento</button>
        ` : ''}
      `;
      document.getElementById('invNo')?.addEventListener('click', () => { wizardDraft.hasInvestments = false; renderWizard(); });
      document.getElementById('invYes')?.addEventListener('click', () => {
        wizardDraft.hasInvestments = true;
        if (!wizardDraft.investments.length) wizardDraft.investments.push({ name: 'Cetes', balance: 5000, annualRatePct: 9.5 });
        renderWizard();
      });
      host.querySelectorAll('[data-inv-name]').forEach((el) => el.addEventListener('input', (e) => { wizardDraft.investments[+el.dataset.invName].name = e.target.value; }));
      host.querySelectorAll('[data-inv-bal]').forEach((el) => el.addEventListener('input', (e) => { wizardDraft.investments[+el.dataset.invBal].balance = Math.max(0, parseFloat(e.target.value) || 0); }));
      host.querySelectorAll('[data-inv-rate]').forEach((el) => el.addEventListener('input', (e) => { wizardDraft.investments[+el.dataset.invRate].annualRatePct = Math.min(100, Math.max(0, parseFloat(e.target.value) || 0)); }));
      host.querySelectorAll('[data-inv-del]').forEach((el) => el.addEventListener('click', () => { wizardDraft.investments.splice(+el.dataset.invDel, 1); renderWizard(); }));
      document.getElementById('btnAddInv')?.addEventListener('click', () => {
        wizardDraft.investments.push({ name: 'GBM', balance: 3000, annualRatePct: 7.5 });
        renderWizard();
      });
    } else {
      const liqSum = wizardDraft.accounts.reduce((s, a) => s + (Number(a.balance) || 0), 0);
      const budSum = wizardDraft.categories.reduce((s, c) => s + (Number(c.budget) || 0), 0);
      host.innerHTML = `
        <h3 class="wiz-title">5. Resumen listo para iniciar</h3>
        <p class="wiz-sub">Al guardar, tu perfil quedará sincronizado tanto en este panel web como en la app Android.</p>
        <div class="grid-2 mt-3">
          <div class="sub-card">
            <span class="f-lbl">Liquidez inicial</span>
            <strong class="kpi-sm tnum">${fmt(liqSum)}</strong>
          </div>
          <div class="sub-card">
            <span class="f-lbl">Presupuesto mensual</span>
            <strong class="kpi-sm tnum">${fmt(budSum)}</strong>
          </div>
          <div class="sub-card">
            <span class="f-lbl">Tarjetas registradas</span>
            <strong class="kpi-sm tnum">${wizardDraft.hasCards ? wizardDraft.cards.length : 0}</strong>
          </div>
          <div class="sub-card">
            <span class="f-lbl">Inversiones activas</span>
            <strong class="kpi-sm tnum">${wizardDraft.hasInvestments ? wizardDraft.investments.length : 0}</strong>
          </div>
        </div>
      `;
    }

    const btnPrev = document.getElementById('btnWizPrev');
    const btnNext = document.getElementById('btnWizNext');
    if (btnPrev) btnPrev.hidden = wizardStep === 1;
    if (btnNext) btnNext.textContent = wizardStep < 5 ? 'Siguiente →' : 'Guardar mi configuración inicial';
  }

  document.getElementById('btnWizPrev')?.addEventListener('click', () => {
    if (wizardStep > 1) { wizardStep--; renderWizard(); }
  });

  document.getElementById('btnWizNext')?.addEventListener('click', async () => {
    if (wizardStep < 5) {
      wizardStep++;
      renderWizard();
      return;
    }
    try {
      const user = await ensureSignedIn();
      const idToken = await user.getIdToken();
      const btn = document.getElementById('btnWizNext');
      btn.disabled = true;
      btn.textContent = 'Guardando...';
      const resp = await fetch('/api/action', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${idToken}`
        },
        body: JSON.stringify({
          action: 'saveOnboarding',
          displayName: user.displayName || '',
          accounts: wizardDraft.accounts,
          categories: wizardDraft.categories,
          creditCards: wizardDraft.hasCards ? wizardDraft.cards : [],
          investments: wizardDraft.hasInvestments ? wizardDraft.investments : []
        })
      });
      const data = await resp.json();
      btn.disabled = false;
      btn.textContent = 'Guardar mi configuración inicial';
      if (!data.ok) throw new Error(data.error || 'No se pudo guardar');
      document.getElementById('wizardSection').hidden = true;
      showToast('¡Bienvenido! Tu cuenta quedó configurada ✓');
    } catch (e) {
      const btn = document.getElementById('btnWizNext');
      if (btn) {
        btn.disabled = false;
        btn.textContent = 'Guardar mi configuración inicial';
      }
    }
  });

  // Quick movement form on Web Dashboard (Deferred Sign-In on Save!)
  const quickForm = document.getElementById('quickMovForm');
  if (quickForm) {
    quickForm.addEventListener('submit', async (e) => {
      e.preventDefault();
      const tipo = document.getElementById('qmTipo').value;
      const monto = parseFloat(document.getElementById('qmMonto').value) || 0;
      const categoria = document.getElementById('qmCat').value.trim() || 'Comida';
      const metodoPago = document.getElementById('qmMetodo').value.trim() || 'Nomina';
      const descripcion = document.getElementById('qmDesc').value.trim() || categoria;
      if (monto <= 0) {
        showToast('Ingresa un monto mayor a 0');
        return;
      }
      try {
        const user = await ensureSignedIn();
        // Ensure profile exists via Firestore Web SDK if brand-new user didn't finish wizard
        if (!profileDoc) {
          const profPath = `user_profiles/${user.uid}`;
          try {
            await setDoc(doc(db, 'user_profiles', user.uid), {
              ownerId: user.uid,
              displayName: (user.displayName || '').slice(0, 120),
              currency: 'MXN',
              onboardingCompleted: false,
              accounts: wizardDraft.accounts.map((a) => ({ ...a, updatedAt: new Date().toISOString().slice(0, 10) })),
              categories: wizardDraft.categories,
              investments: [],
              savingsGoals: [],
              createdAt: serverTimestamp(),
              updatedAt: serverTimestamp()
            });
          } catch (err) {
            handleFirestoreError(err, OperationType.CREATE, profPath);
          }
        }
        const idToken = await user.getIdToken();
        const resp = await fetch('/api/action', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Authorization: `Bearer ${idToken}`
          },
          body: JSON.stringify(
            tipo === 'ingreso'
              ? { action: 'addIncome', monto, concepto: descripcion, destino: metodoPago }
              : { action: 'addExpense', monto, categoria, descripcion, metodoPago }
          )
        });
        const res = await resp.json();
        if (!res.ok) throw new Error(res.error || 'Error');
        document.getElementById('qmMonto').value = '';
        document.getElementById('qmDesc').value = '';
        showToast(res.message || 'Movimiento registrado ✓');
      } catch (_err) {
        // Handled by ensureSignedIn / toast
      }
    });
  }

  function renderDashboard() {
    const accounts = profileDoc && Array.isArray(profileDoc.accounts)
      ? profileDoc.accounts
      : wizardDraft.accounts;
    const categories = profileDoc && Array.isArray(profileDoc.categories)
      ? profileDoc.categories
      : wizardDraft.categories;
    const investments = profileDoc && Array.isArray(profileDoc.investments)
      ? profileDoc.investments
      : [];

    const liqTotal = accounts.reduce((s, a) => s + (Number(a.balance) || 0), 0)
      + investments.reduce((s, i) => s + (Number(i.balance) || 0), 0);

    const curMonth = new Date().toISOString().slice(0, 7);
    const monthTx = txList.filter((t) => t.monthKey === curMonth);
    const spentOp = monthTx
      .filter((t) => t.tipo === 'gasto' && !String(t.categoria || '').toLowerCase().includes('tarjeta'))
      .reduce((s, t) => s + (Number(t.monto) || 0), 0);
    const budgetTotal = categories
      .filter((c) => c.operational !== false && !String(c.name || '').toLowerCase().includes('tarjeta'))
      .reduce((s, c) => s + (Number(c.budget) || 0), 0);

    const heroEl = document.getElementById('dashHeroTotal');
    const heroSub = document.getElementById('dashHeroSub');
    const pillsEl = document.getElementById('dashAccountPills');
    const paceAmt = document.getElementById('dashPaceAmt');
    const paceBar = document.getElementById('dashPaceBar');
    const cardsBox = document.getElementById('dashCardsBox');
    const movBox = document.getElementById('dashMovBox');

    if (heroEl) heroEl.textContent = fmt(liqTotal);
    if (heroSub) {
      heroSub.textContent = currentUser
        ? `Libre de presupuesto este mes: ${fmt(budgetTotal - spentOp)}`
        : 'Vista interactiva · Inicia sesión con Google para sincronizar tu cuenta';
    }
    if (pillsEl) {
      pillsEl.innerHTML = accounts
        .map((a) => `<span class="hero-pill">${escapeHtml(a.name)}: <strong class="tnum">${fmt(a.balance)}</strong></span>`)
        .join('');
    }
    if (paceAmt) {
      paceAmt.innerHTML = `<strong class="tnum">${fmt(spentOp)}</strong> <span class="muted">de ${fmt(budgetTotal)}</span>`;
    }
    if (paceBar) {
      const pct = budgetTotal > 0 ? Math.min(100, Math.round((spentOp / budgetTotal) * 100)) : 0;
      paceBar.style.width = `${pct}%`;
    }

    // Populate quick movement dropdowns
    const catSel = document.getElementById('qmCat');
    const metSel = document.getElementById('qmMetodo');
    if (catSel) {
      const prev = catSel.value;
      catSel.innerHTML = categories.map((c) => `<option value="${escapeHtml(c.name)}">${escapeHtml(c.name)}</option>`).join('');
      if (prev) catSel.value = prev;
    }
    if (metSel) {
      const prevM = metSel.value;
      const methods = [
        ...accounts.map((a) => a.name),
        ...cardsList.map((c) => (c.name.toLowerCase().startsWith('tc ') ? c.name : `TC ${c.name}`))
      ];
      metSel.innerHTML = methods.map((m) => `<option value="${escapeHtml(m)}">${escapeHtml(m)}</option>`).join('');
      if (prevM) metSel.value = prevM;
    }

    if (cardsBox) {
      if (!cardsList.length) {
        cardsBox.innerHTML = `<p class="muted text-sm">Aún no has agregado tarjetas de crédito. Puedes configurarlas en el asistente inicial o desde la app Android.</p>`;
      } else {
        cardsBox.innerHTML = cardsList.map((c) => {
          const pct = c.creditLimit > 0 ? Math.min(100, Math.round((c.currentDebt / c.creditLimit) * 100)) : 0;
          return `
            <div class="sub-card">
              <div class="row-between">
                <strong>${escapeHtml(c.name)}</strong>
                <span class="muted text-xs tnum">Corte día ${c.cutoffDay} · Pago día ${c.paymentDay}</span>
              </div>
              <div class="grid-2 mt-2 text-sm tnum">
                <div><span class="muted text-xs">Disponible</span><div class="pos-txt font-semibold">${fmt(c.availableCredit)}</div></div>
                <div style="text-align:right"><span class="muted text-xs">Saldo final</span><div class="font-semibold">${fmt(c.currentDebt)}</div></div>
              </div>
              <div class="bar-track mt-2"><div class="bar-fill" style="width:${pct}%"></div></div>
            </div>
          `;
        }).join('');
      }
    }

    if (movBox) {
      if (!monthTx.length) {
        movBox.innerHTML = `<p class="muted text-sm">Sin movimientos este mes. Registra tu primer gasto o ingreso arriba o desde el widget de tu Android.</p>`;
      } else {
        movBox.innerHTML = monthTx.slice(0, 12).map((t) => `
          <div class="mov-row">
            <div>
              <div class="font-semibold text-sm">${escapeHtml(t.descripcion)}</div>
              <div class="muted text-xs">${escapeHtml(t.fechaIso)} · ${escapeHtml(t.categoria)} · ${escapeHtml(t.metodoPago)}</div>
            </div>
            <div class="tnum font-semibold text-sm ${t.tipo === 'ingreso' ? 'pos-txt' : ''}">
              ${t.tipo === 'ingreso' ? '+' : '−'}${fmt(t.monto)}
            </div>
          </div>
        `).join('');
      }
    }
  }

  // Load APK release info & QR
  fetch('/api/app-version')
    .then((r) => r.json())
    .then((info) => {
      if (!info.ok) return;
      const dlBtn = document.getElementById('btnDownloadApk');
      const verBadge = document.getElementById('apkVerBadge');
      if (dlBtn) dlBtn.href = info.apkUrl;
      if (verBadge) verBadge.textContent = `Versión ${info.versionName} · Instalación gratuita`;
    })
    .catch(() => {});

  renderWizard();
  renderDashboard();
}

function escapeHtml(s) {
  return String(s || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}
