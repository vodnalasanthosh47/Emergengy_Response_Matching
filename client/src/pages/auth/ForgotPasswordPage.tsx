import { Link, useNavigate } from 'react-router';
import { ArrowLeft } from 'lucide-react';
import { Alert } from '../../components/Alert';
import { AuthLayout } from '../../components/AuthLayout';
import { Button } from '../../components/Button';
import { OtpInput } from '../../components/OtpInput';
import { TextField } from '../../components/TextField';
import { useForgotPassword } from '../../presentation/auth/useForgotPassword';
import { useDocumentTitle } from '../../presentation/useDocumentTitle';

/** Hides most of the address on the code screen: "a•••@example.com". */
function maskEmail(email: string): string {
  const [name, domain] = email.trim().split('@');
  return name && domain ? `${name[0]}•••@${domain}` : email;
}

/** Forgot password: email → 6-digit code → new password, one step per screen. */
export function ForgotPasswordPage() {
  useDocumentTitle('Reset password');
  const navigate = useNavigate();
  const vm = useForgotPassword();
  const expired = vm.failure?.toLowerCase().includes('start again');

  return (
    <AuthLayout>
      <Link to="/" className="mb-4 inline-flex min-h-11 items-center gap-1 text-sm text-slate-600 hover:text-slate-900">
        <ArrowLeft aria-hidden className="size-4" /> Back to log in
      </Link>
      <p className="text-xs font-medium text-slate-500">
        Step {vm.step === 'email' ? 1 : vm.step === 'code' ? 2 : 3} of 3
      </p>

      {vm.step === 'email' && (
        <form noValidate className="space-y-4" onSubmit={(e) => { e.preventDefault(); void vm.sendCode(); }}>
          <h1 className="text-2xl font-semibold text-slate-900">Reset password</h1>
          <p className="text-sm text-slate-600">We'll email you a 6-digit code.</p>
          {vm.failure && <Alert tone="danger">{vm.failure}</Alert>}
          <TextField label="Email" type="email" autoComplete="email" value={vm.email} onChange={(e) => vm.setEmail(e.target.value)} error={vm.fieldError} placeholder="name@example.com" autoFocus />
          <Button type="submit" variant="primary" fullWidth loading={vm.pending}>Send code</Button>
        </form>
      )}

      {vm.step === 'code' && (
        <form noValidate className="space-y-4" onSubmit={(e) => { e.preventDefault(); void vm.verifyCode(); }}>
          <h1 className="text-2xl font-semibold text-slate-900">Check your email</h1>
          <p className="text-sm text-slate-600">
            If {maskEmail(vm.email)} has an account, we sent a code to it. The code expires in 10 minutes.
          </p>
          {vm.failure && <Alert tone="danger">{vm.failure}</Alert>}
          <OtpInput label="6-digit code" value={vm.code} onChange={vm.setCode} error={vm.fieldError} autoFocus />
          <Button type="submit" variant="primary" fullWidth loading={vm.pending}>Verify</Button>
          <p className="text-sm text-slate-600">
            Didn't get it?{' '}
            {vm.resendIn > 0 ? (
              <span>You can ask for a new code in {vm.resendIn} s.</span>
            ) : (
              <button type="button" onClick={() => void vm.sendCode()} className="font-medium text-brand-700 underline-offset-2 hover:underline">Send a new code</button>
            )}
          </p>
        </form>
      )}

      {vm.step === 'password' && (
        <form
          noValidate
          className="space-y-4"
          onSubmit={async (e) => {
            e.preventDefault();
            const home = await vm.savePassword();
            if (home) navigate(home, { replace: true });
          }}
        >
          <h1 className="text-2xl font-semibold text-slate-900">Set a new password</h1>
          {vm.failure && (
            <Alert tone="danger" action={expired ? <Button variant="ghost" onClick={vm.restart}>Start again</Button> : undefined}>
              {vm.failure}
            </Alert>
          )}
          <TextField label="New password" type="password" autoComplete="new-password" value={vm.password} onChange={(e) => vm.setPassword(e.target.value)} hint="At least 8 characters" autoFocus />
          <TextField label="Confirm password" type="password" autoComplete="new-password" value={vm.confirm} onChange={(e) => vm.setConfirm(e.target.value)} error={vm.fieldError} />
          <p className="text-sm text-slate-600">You'll be signed out on your other devices.</p>
          <Button type="submit" variant="primary" fullWidth loading={vm.pending}>Save and log in</Button>
        </form>
      )}
    </AuthLayout>
  );
}
