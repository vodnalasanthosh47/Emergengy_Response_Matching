import { Link } from 'react-router';
import { AuthLayout } from '../../components/AuthLayout';
import { useDocumentTitle } from '../../presentation/useDocumentTitle';

export function NotFoundPage() {
  useDocumentTitle('Page not found');
  return (
    <AuthLayout>
      <h1 className="text-2xl font-semibold">Page not found</h1>
      <p className="mt-2 text-sm text-slate-600">The link may be old or mistyped.</p>
      <Link to="/" className="mt-4 inline-block font-medium text-brand-700 underline">Go to the start</Link>
    </AuthLayout>
  );
}
