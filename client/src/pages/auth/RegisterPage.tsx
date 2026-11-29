import { Link, Navigate, useNavigate, useParams } from 'react-router';
import { ArrowLeft } from 'lucide-react';
import { Alert } from '../../components/Alert';
import { AuthLayout } from '../../components/AuthLayout';
import { Button } from '../../components/Button';
import { LocationSearchField } from '../../components/LocationSearchField';
import { TextField } from '../../components/TextField';
import { isRole, ROLE_INFO, type Role } from '../../models/role';
import { useRegister } from '../../presentation/auth/useRegister';
import { useDocumentTitle } from '../../presentation/useDocumentTitle';

export function RegisterPage() {
  const { role } = useParams();
  if (!isRole(role)) return <Navigate to="/" replace />;
  return <RegisterForm role={role} />;
}


function RegisterForm({ role }: { role: Role }) {
  useDocumentTitle('Create account');
  const navigate = useNavigate();
  const vm = useRegister(role);
  return (
    <AuthLayout>
      <Link to={`/login/${role}`} className="mb-4 inline-flex min-h-11 items-center gap-1 text-sm text-slate-600 hover:text-slate-900">
        <ArrowLeft aria-hidden className="size-4" /> Log in instead
      </Link>
      <h1 className="text-2xl font-semibold text-slate-900">Create account</h1>
      <p className="mt-1 text-sm text-slate-600">{ROLE_INFO[role].title}</p>
      <form
        noValidate
        className="mt-6 space-y-4"
        onSubmit={async (e) => {
          e.preventDefault();
          const home = await vm.submit();
          if (home) navigate(home, { replace: true });
        }}
      >
        {vm.failure && <Alert tone="danger">{vm.failure}</Alert>}
        <TextField label={role === 'organisation' ? 'Organisation name' : 'Full name'} autoComplete={role === 'organisation' ? 'organization' : 'name'} value={vm.form.name} onChange={(e) => vm.set('name')(e.target.value)} error={vm.errors.name} />
        <TextField label="Email" type="email" autoComplete="email" value={vm.form.email} onChange={(e) => vm.set('email')(e.target.value)} error={vm.errors.email} placeholder="name@example.com" />
        <TextField label="Phone" type="tel" autoComplete="tel" value={vm.form.contact} onChange={(e) => vm.set('contact')(e.target.value)} error={vm.errors.contact} placeholder="+91 98450 00000" />
        <TextField label="Password" type="password" autoComplete="new-password" value={vm.form.password} onChange={(e) => vm.set('password')(e.target.value)} error={vm.errors.password} hint="At least 8 characters" />
        {role === 'volunteer' && (
          <div className="grid grid-cols-2 gap-3">
            <TextField label="Can carry (kg)" type="number" inputMode="decimal" min={1} value={vm.form.totalCapacity} onChange={(e) => vm.set('totalCapacity')(e.target.value)} error={vm.errors.totalCapacity} />
            <TextField label="Passenger seats" type="number" inputMode="numeric" min={0} value={vm.form.transportSeats} onChange={(e) => vm.set('transportSeats')(e.target.value)} error={vm.errors.transportSeats} hint="0 if no vehicle" />
          </div>
        )}
        <LocationSearchField
          label="Address"
          value={vm.location}
          onChange={vm.setLocation}
          error={vm.errors.location}
          placeholder="Search for your address"
        />
        <Button type="submit" variant="primary" fullWidth loading={vm.pending}>Create account</Button>
      </form>
    </AuthLayout>
  );
}
