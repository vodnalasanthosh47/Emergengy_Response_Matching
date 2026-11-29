import { useState } from 'react';
import { useNavigate } from 'react-router';
import { Bike, User, Warehouse } from 'lucide-react';
import { AuthLayout } from '../../components/AuthLayout';
import { Button } from '../../components/Button';
import { ChoiceChips } from '../../components/ChoiceChips';
import { ROLE_INFO, ROLES, type Role } from '../../models/role';
import { useDocumentTitle } from '../../presentation/useDocumentTitle';

const ICONS = { user: <User className="size-6" />, bike: <Bike className="size-6" />, warehouse: <Warehouse className="size-6" /> };

/** Step 1: who are you? The choice tailors the next screens. */
export function ChooseRolePage() {
  useDocumentTitle('Welcome');
  const navigate = useNavigate();
  const [role, setRole] = useState<Role>('user');
  return (
    <AuthLayout>
      <h1 className="text-2xl font-semibold text-slate-900">Welcome</h1>
      <p className="mt-1 text-sm text-slate-600">Choose how you use ReliefLink.</p>
      <form
        className="mt-6 space-y-6"
        onSubmit={(e) => {
          e.preventDefault();
          navigate(`/login/${role}`);
        }}
      >
        <ChoiceChips
          legend="Who are you?"
          name="role"
          layout="cards"
          value={role}
          onChange={setRole}
          options={ROLES.map((r) => ({ value: r, label: ROLE_INFO[r].title, description: ROLE_INFO[r].description, icon: ICONS[ROLE_INFO[r].icon] }))}
        />
        <Button type="submit" variant="primary" fullWidth>Continue</Button>
      </form>
    </AuthLayout>
  );
}
