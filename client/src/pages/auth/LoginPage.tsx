import { Link, Navigate, useNavigate, useParams } from 'react-router';
import { ArrowLeft } from 'lucide-react';
import { Alert } from '../../components/Alert';
import { AuthLayout } from '../../components/AuthLayout';
import { Button } from '../../components/Button';
import { TextField } from '../../components/TextField';
import { isRole, ROLE_INFO, type Role } from '../../models/role';
import { useLogin } from '../../presentation/auth/useLogin';
import { setFlashNotice } from '../../presentation/flashNotice';
import { useDocumentTitle } from '../../presentation/useDocumentTitle';

export function LoginPage() {
  const { role } = useParams();
  if (!isRole(role)) return <Navigate to="/" replace />;
  return <LoginForm role={role} />;
}

function LoginForm({ role }: { role: Role }) {
  useDocumentTitle('Log in');
  const navigate = useNavigate();
  const vm = useLogin(role);
  return (
    <AuthLayout>
      <Link to="/" className="mb-4 inline-flex min-h-11 items-center gap-1 text-sm text-slate-600 hover:text-slate-900">
        <ArrowLeft aria-hidden className="size-4" /> {ROLE_INFO[role].title}
      </Link>
      <h1 className="text-2xl font-semibold text-slate-900">Log in</h1>
      <form
        noValidate
        className="mt-6 space-y-4"
        onSubmit={async (e) => {
          e.preventDefault();
          const res = await vm.submit();
          if (!res) return;
          if (res.actualRole) setFlashNotice(`This account belongs to ${ROLE_INFO[res.actualRole].withArticle}, so you're signed in to that part of the app.`);
          navigate(res.home, { replace: true });
        }}
      >
        {vm.failure && <Alert tone="danger">{vm.failure}</Alert>}
        <TextField label="Email" type="email" autoComplete="email" value={vm.email} onChange={(e) => vm.setEmail(e.target.value)} error={vm.errors.email} placeholder="name@example.com" />
        <TextField label="Password" type="password" autoComplete="current-password" value={vm.password} onChange={(e) => vm.setPassword(e.target.value)} error={vm.errors.password} />
        <div className="text-right">
          <Link to="/forgot-password" className="text-sm font-medium text-brand-700 underline-offset-2 hover:underline">Forgot password?</Link>
        </div>
        <Button type="submit" variant="primary" fullWidth loading={vm.pending}>Log in</Button>
      </form>
      <p className="mt-6 text-center text-sm text-slate-600">
        New here?{' '}
        <Link to={`/register/${role}`} className="font-medium text-brand-700 underline-offset-2 hover:underline">Create an account</Link>
      </p>
    </AuthLayout>
  );
}
