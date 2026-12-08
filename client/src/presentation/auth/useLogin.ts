import { useState } from 'react';
import { authApi } from '../../api/authApi';
import { ROLE_INFO, type Role } from '../../models/role';
import { useSession } from '../SessionContext';
import { emailError, hasErrors } from '../validation';
import { errorMessage } from '../../api/http';

export interface LoginResult {
  home: string;
  /** Set when the account is not the kind the person picked on the first screen. */
  actualRole: Role | null;
}

/** The login form: fields, checks, and signing in. */
export function useLogin(chosenRole: Role) {
  const { signIn } = useSession();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState<{ email?: string | null; password?: string | null }>({});
  const [failure, setFailure] = useState<string | null>(null);
  const [pending, setPending] = useState(false);

  const submit = async (): Promise<LoginResult | null> => {
    const found = { email: emailError(email), password: password ? null : 'Enter your password' };
    setErrors(found);
    setFailure(null);
    if (hasErrors(found)) return null;
    setPending(true);
    try {
      const res = await authApi.login(email.trim(), password);
      const session = signIn(res.token);
      return { home: ROLE_INFO[session.role].home, actualRole: session.role === chosenRole ? null : session.role };
    } catch (e) {
      setFailure(errorMessage(e));
      return null;
    } finally {
      setPending(false);
    }
  };

  return { email, setEmail, password, setPassword, errors, failure, pending, submit };
}
