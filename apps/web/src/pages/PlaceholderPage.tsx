import { EmptyState } from '../components/ui';

export function PlaceholderPage({ title, stage }: { title: string; stage: string }) {
  return (
    <section className="placeholder-page">
      <EmptyState title={title} description={`${stage} 已预留导航入口。`} />
    </section>
  );
}
