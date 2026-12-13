import { useEffect, useRef, useState, type ChangeEvent, type ClipboardEvent, type FormEvent } from 'react'
import type { IScannerControls } from '@zxing/browser'
import './App.css'

type AccountSummary = {
  id: number
  accountNumber: string
  currency: string
  availableBalance: number
  qrPayable: boolean
}

type Account = {
  username: string
  ownerName: string
  accountNumber: string
  currency: string
  availableBalance: number
  accounts: AccountSummary[]
}

type QrPreview = {
  paymentId: string
  merchantName: string
  recipientAccount: string
  recipientName: string
  amountRsd: number
  currency: string
  expiresAt: string
}

type PaymentResult = {
  status: string
  message: string
}

type ApiError = {
  detail?: string
  message?: string
}

const csrfToken = { current: '' }

async function loadCsrfToken() {
  const response = await fetch('/api/mobile/csrf', { credentials: 'include' })
  if (!response.ok) {
    throw new Error('Ne mogu da uspostavim sigurnu sesiju sa bankom.')
  }
  const result = (await response.json()) as { token: string }
  csrfToken.current = result.token
}

async function request<T>(path: string, method = 'GET', body?: unknown): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' }
  const requestMethod = method.toUpperCase()
  if (!['GET', 'HEAD', 'OPTIONS', 'TRACE'].includes(requestMethod)) {
    await loadCsrfTokenIfMissing()
    headers['X-XSRF-TOKEN'] = csrfToken.current
  }
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json'
  }
  const response = await fetch(path, {
    method,
    credentials: 'include',
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  const text = await response.text()
  const result = text ? (JSON.parse(text) as T & ApiError) : (undefined as T)
  if (!response.ok) {
    const error = result as ApiError | undefined
    throw new Error(error?.detail ?? error?.message ?? 'Zahtev nije uspeo. Pokušajte ponovo.')
  }
  return result
}

async function loadCsrfTokenIfMissing() {
  if (!csrfToken.current) {
    await loadCsrfToken()
  }
}

function formatMoney(amount: number, currency: string) {
  return new Intl.NumberFormat('sr-RS', {
    style: 'currency',
    currency,
    minimumFractionDigits: 2,
  }).format(amount)
}

function App() {
  const [account, setAccount] = useState<Account | null>(null)
  const [payerAccountId, setPayerAccountId] = useState<number | null>(null)
  const [ready, setReady] = useState(false)
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [payload, setPayload] = useState('')
  const [preview, setPreview] = useState<QrPreview | null>(null)
  const [paymentResult, setPaymentResult] = useState<PaymentResult | null>(null)
  const [busy, setBusy] = useState(false)
  const [scanning, setScanning] = useState(false)
  const [error, setError] = useState('')
  const videoRef = useRef<HTMLVideoElement>(null)
  const scannerRef = useRef<IScannerControls | null>(null)
  const lastScannedRef = useRef('')

  useEffect(() => {
    loadCsrfToken()
      .then(() => request<Account>('/api/mobile/me'))
      .then(setAccount)
      .catch(() => setAccount(null))
      .finally(() => setReady(true))
  }, [])

  useEffect(() => () => scannerRef.current?.stop(), [])

  async function login(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      const signedIn = await request<Account>('/api/mobile/login', 'POST', { username, password })
      csrfToken.current = ''
      await loadCsrfToken()
      setAccount(signedIn)
      setPassword('')
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Prijava nije uspela.')
    } finally {
      setBusy(false)
    }
  }

  async function logout() {
    setBusy(true)
    setError('')
    try {
      await request<void>('/api/mobile/logout', 'POST')
      csrfToken.current = ''
      setAccount(null)
      setPreview(null)
      setPayload('')
      setPaymentResult(null)
      await loadCsrfToken()
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Odjava nije uspela.')
    } finally {
      setBusy(false)
    }
  }

  async function validatePayload(value = payload) {
    const cleanPayload = value.trim()
    setError('')
    setPaymentResult(null)
    setPreview(null)
    if (!cleanPayload) {
      setError('Skenirajte QR kod, učitajte sliku ili nalepite njegov tekst.')
      return
    }
    setBusy(true)
    try {
      const result = await request<QrPreview>('/api/mobile/qr/validate', 'POST', { payload: cleanPayload })
      setPayload(cleanPayload)
      setPreview(result)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'QR kod nije ispravan.')
    } finally {
      setBusy(false)
    }
  }

  async function pay() {
    setBusy(true)
    setError('')
    try {
      const result = await request<PaymentResult>('/api/mobile/qr/pay', 'POST', {
        payload,
        accountId: payerAccountId ?? undefined,
      })
      setPaymentResult(result)
      setPreview(null)
      if (result.status === 'SUCCESS') {
        setAccount(await request<Account>('/api/mobile/me'))
      }
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Plaćanje nije uspelo.')
    } finally {
      setBusy(false)
    }
  }

  async function startScanner() {
    setError('')
    setPaymentResult(null)
    setScanning(true)
    lastScannedRef.current = ''
    try {
      const { BrowserQRCodeReader } = await import('@zxing/browser')
      const reader = new BrowserQRCodeReader()
      scannerRef.current = await reader.decodeFromVideoDevice(undefined, videoRef.current!, (result) => {
        if (result && result.getText() !== lastScannedRef.current) {
          lastScannedRef.current = result.getText()
          scannerRef.current?.stop()
          setScanning(false)
          setPayload(result.getText())
          void validatePayload(result.getText())
        }
      })
    } catch (reason) {
      scannerRef.current?.stop()
      setScanning(false)
      setError(reason instanceof Error ? reason.message : 'Kamera nije dostupna.')
    }
  }

  function stopScanner() {
    scannerRef.current?.stop()
    scannerRef.current = null
    setScanning(false)
  }

  async function decodeQrImage(file: File) {
    if (!file.type.startsWith('image/')) {
      setError('Izaberite datoteku slike sa QR kodom.')
      return
    }

    stopScanner()
    setError('')
    setPreview(null)
    setPaymentResult(null)
    setBusy(true)
    const imageUrl = URL.createObjectURL(file)
    try {
      const { BrowserQRCodeReader } = await import('@zxing/browser')
      const reader = new BrowserQRCodeReader()
      const result = await reader.decodeFromImageUrl(imageUrl)
      await validatePayload(result.getText())
    } catch {
      setError('Nije pronađen čitljiv QR kod na izabranoj slici.')
    } finally {
      URL.revokeObjectURL(imageUrl)
      setBusy(false)
    }
  }

  async function readQrImage(event: ChangeEvent<HTMLInputElement>) {
    const input = event.currentTarget
    const file = input.files?.[0]
    input.value = ''
    if (file) await decodeQrImage(file)
  }

  async function pasteQrImage(event: ClipboardEvent<HTMLElement>) {
    const image = Array.from(event.clipboardData.items).find((item) => item.type.startsWith('image/'))
    const file = image?.getAsFile()
    if (!file) return
    event.preventDefault()
    await decodeQrImage(file)
  }

  if (!ready) {
    return <main className="shell loading">Povezivanje sa bankom...</main>
  }

  if (!account) {
    return (
      <main className="shell">
        <header className="topbar">
          <div className="brand-mark">B</div>
          <div>
            <p className="eyebrow">ACQUIRER BANKA</p>
            <strong>Mobilno bankarstvo</strong>
          </div>
          <span className="secure-badge">SIGURNA PRIJAVA</span>
        </header>
        <section className="login-layout">
          <div className="welcome">
            <span className="welcome-icon">↗</span>
            <p className="eyebrow">INSTANT PLAĆANJA</p>
            <h1>Plati brzo.<br />Plati sigurno.</h1>
            <p>Skeniraj NBS IPS QR kod, proveri primaoca i potvrdi plaćanje sa svog računa.</p>
            <div className="demo-hint">
              <strong>Demo nalozi za testiranje</strong>
              <span>petar / petar123 · ana / ana123 · marko / marko123</span>
            </div>
          </div>
          <form className="panel login-panel" onSubmit={login}>
            <p className="eyebrow">DOBRO DOŠLI</p>
            <h2>Prijavite se</h2>
            <label>
              Korisničko ime
              <input autoComplete="username" value={username} onChange={(event) => setUsername(event.target.value)} required />
            </label>
            <label>
              Lozinka
              <input type="password" autoComplete="current-password" value={password}
                onChange={(event) => setPassword(event.target.value)} required />
            </label>
            {error && <p className="notice error" role="alert">{error}</p>}
            <button className="primary-button" disabled={busy}>{busy ? 'Prijavljivanje...' : 'Prijavi se'}</button>
            <p className="fine-print">Test aplikacija za SEP projekat. Ne koristite stvarne bankarske podatke.</p>
          </form>
        </section>
      </main>
    )
  }

  return (
    <main className="shell" onPaste={(event) => void pasteQrImage(event)}>
      <header className="topbar">
        <div className="brand-mark">B</div>
        <div>
          <p className="eyebrow">ACQUIRER BANKA</p>
          <strong>Mobilno bankarstvo</strong>
        </div>
        <button className="text-button" onClick={logout} disabled={busy}>Odjavi se</button>
      </header>

      <section className="account-card">
        <div>
          <p className="eyebrow">MOJ RAČUN · {account.accountNumber}</p>
          <h1>{account.ownerName}</h1>
          <p>Raspoloživo stanje</p>
          <strong className="balance">{formatMoney(account.availableBalance, account.currency)}</strong>
        </div>
        <span className="account-icon">{account.currency}</span>
      </section>
      {account.accounts.length > 1 && (
        <section className="panel">
          <p className="eyebrow">SVI RAČUNI</p>
          <dl className="payment-details">
            {account.accounts.map((a) => (
              <div key={a.id}>
                <dt>{a.accountNumber} · {a.currency}{a.qrPayable ? '' : ' (devizni)'}</dt>
                <dd>{formatMoney(a.availableBalance, a.currency)}</dd>
              </div>
            ))}
          </dl>
        </section>
      )}

      <section className="payment-layout">
        <div className="panel scan-panel">
          <div className="section-heading">
            <div>
              <p className="eyebrow">IPS SKENIRAJ</p>
              <h2>Skenirajte i platite</h2>
            </div>
            <span className="step-number">01</span>
          </div>
          <p className="muted">Usmerite kameru ka NBS IPS QR kodu na stranici za plaćanje.</p>
          <div className={`camera-frame ${scanning ? 'is-scanning' : ''}`}>
            <video ref={videoRef} muted playsInline aria-label="Pregled kamere za skeniranje QR koda" />
            {!scanning && <div className="camera-placeholder"><span>▦</span><strong>Kamera spremna</strong></div>}
            {scanning && <div className="scan-line" />}
          </div>
          <div className="button-row">
            {!scanning
              ? <button className="primary-button" onClick={startScanner}>Otvori kameru</button>
              : <button className="secondary-button" onClick={stopScanner}>Zaustavi kameru</button>}
            <label className="secondary-button upload-button">
              Učitaj sliku QR koda
              <input type="file" accept="image/*" onChange={(event) => void readQrImage(event)} disabled={busy} />
            </label>
          </div>
          <p className="muted image-upload-hint">Možete i da kopirate screenshot i nalepite ga ovde pomoću Ctrl+V.</p>
          <div className="divider"><span>ili unesite tekst</span></div>
          <label className="payload-label">
            NBS IPS QR sadržaj
            <textarea rows={4} value={payload} onChange={(event) => setPayload(event.target.value)}
              placeholder="K:PR|V:01|C:1|R:...|N:...|I:RSD..." />
          </label>
          <button className="secondary-button full-width" onClick={() => void validatePayload()} disabled={busy}>
            {busy ? 'Provera...' : 'Proveri QR nalog'}
          </button>
        </div>

        <div className="panel confirmation-panel">
          <div className="section-heading">
            <div>
              <p className="eyebrow">POTVRDA NALOGA</p>
              <h2>Detalji plaćanja</h2>
            </div>
            <span className="step-number">02</span>
          </div>
          {!preview && !paymentResult && (
            <div className="empty-state">
              <span className="empty-icon">✓</span>
              <strong>Ovde proverite nalog</strong>
              <p>Podaci o primaocu i iznosu pojaviće se nakon uspešne provere QR koda.</p>
            </div>
          )}
          {preview && (
            <>
              <div className="payee">
                <span className="payee-icon">P</span>
                <div><p className="eyebrow">PLAĆATE</p><strong>{preview.merchantName}</strong></div>
              </div>
              <dl className="payment-details">
                <div><dt>Primalac</dt><dd>{preview.recipientName}</dd></div>
                <div><dt>Račun primaoca</dt><dd>{preview.recipientAccount}</dd></div>
                <div><dt>Valuta plaćanja</dt><dd>{preview.currency}</dd></div>
                <div className="total-row"><dt>Ukupno</dt><dd>{formatMoney(preview.amountRsd, preview.currency)}</dd></div>
              </dl>
              <label className="payload-label">
                Plaćam sa računa
                <select
                  value={payerAccountId ?? account.accounts.find((a) => a.qrPayable)?.id ?? ''}
                  onChange={(event) => setPayerAccountId(Number(event.target.value))}
                >
                  {account.accounts.map((a) => (
                    <option key={a.id} value={a.id} disabled={!a.qrPayable}>
                      {a.accountNumber} · {formatMoney(a.availableBalance, a.currency)}
                      {a.qrPayable ? '' : ' — IPS QR samo sa dinarskog računa'}
                    </option>
                  ))}
                </select>
              </label>
              <p className="notice warning">Proverite primaoca i iznos. Plaćanje se izvršava odmah i ne može se opozvati.</p>
              <button className="primary-button" onClick={() => void pay()} disabled={busy}>
                {busy ? 'Obrada plaćanja...' : `Potvrdi plaćanje ${formatMoney(preview.amountRsd, preview.currency)}`}
              </button>
            </>
          )}
          {paymentResult && (
            <div className={`result-state ${paymentResult.status === 'SUCCESS' ? 'success' : 'failure'}`}>
              <span className="result-icon">{paymentResult.status === 'SUCCESS' ? '✓' : '!'}</span>
              <strong>{paymentResult.status === 'SUCCESS' ? 'Plaćanje je uspešno' : 'Plaćanje nije izvršeno'}</strong>
              <p>{paymentResult.message}</p>
              <button className="secondary-button" onClick={() => { setPaymentResult(null); setPayload('') }}>
                Novo plaćanje
              </button>
            </div>
          )}
          {error && <p className="notice error" role="alert">{error}</p>}
        </div>
      </section>
      <footer>Zaštićena demo aplikacija · Vaš PIN i podaci se ne dele sa prodavcem</footer>
    </main>
  )
}

export default App
