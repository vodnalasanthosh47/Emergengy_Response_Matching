import { useEffect, useState } from 'react';
import { authApi } from '../../api/authApi';
import { ROLE_INFO } from '../../models/role';
import { useSession } from '../SessionContext';
import { emailError, passwordError } from '../validation';
import { errorMessage } from '../../api/http';

export type ResetStep = 'email' | 'code' | 'password';

/** Matches RESET_RESEND_AFTER on the server. */
export const RESEND_AFTER_S = 60;

/**
 * The three-step reset (FR19): email → 6-digit code → new password. The server answers the same
 * for unknown emails, so the flow always moves on to the code step.
 */
export function useForgotPassword() {
  const { signIn } = useSession();
  const [step, setStep] = useState<ResetStep>('email');
  const [email, setEmail] = useState('');
  const [code, setCode] = useState('');
  const [resetToken, setResetToken] = useState<string | null>(null);
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [failure, setFailure] = useState<string | null>(null);
  const [pending, setPending] = useState(false);
  const [resendIn, setResendIn] = useState(0);

  useEffect(() => {
    if (resendIn <= 0) return;
    const t = setTimeout(() => setResendIn((s) => s - 1), 1000);
    return () => clearTimeout(t);
  }, [resendIn]);

  const attempt = async (fn: () => Promise<void>) => {
    setFailure(null);
    setPending(true);
    try {
      await fn();
    } catch (e) {
      setFailure(errorMessage(e));
    } finally {
      setPending(false);
    }
  };

  const sendCode = () => {
    const err = emailError(email);
    setFieldError(err);
    if (err) return Promise.resolve();
    return attempt(async () => {
      await authApi.forgotPassword(email.trim());
      setCode('');
      setResendIn(RESEND_AFTER_S);
      setStep('code');
    });
  };

  const verifyCode = () => {
    const err = /^\d{6}$/.test(code) ? null : 'Enter the 6-digit code from the email';
    setFieldError(err);
    if (err) return Promise.resolve();
    return attempt(async () => {
      const res = await authApi.verifyResetCode(email.trim(), code);
      setResetToken(res.resetToken);
      setStep('password');
    });
  };

  /** Returns where to go once the password is set (the person is signed in), or null. */
  const savePassword = async (): Promise<string | null> => {
    const err = passwordError(password) ?? (password === confirm ? null : "The passwords don't match");
    setFieldError(err);
    if (err || !resetToken) return null;
    let home: string | null = null;
    await attempt(async () => {
      const res = await authApi.resetPassword(resetToken, password);
      home = ROLE_INFO[signIn(res.token).role].home;
    });
    return home;
  };

  /** Back to the start, e.g. when the reset link expired. */
  const restart = () => {
    setStep('email');
    setCode('');
    setResetToken(null);
    setFailure(null);
    setFieldError(null);
  };

  return {
    step, email, setEmail, code, setCode, password, setPassword, confirm, setConfirm,
    fieldError, failure, pending, resendIn, sendCode, verifyCode, savePassword, restart,
  };
}
