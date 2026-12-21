import { Bot } from 'lucide-react';

export function CanvasAiAssistantButton({ onClick }: { onClick: () => void }) {
  return (
    <button type="button" className="canvas-ai-fab" aria-label="打开 AI 建模助手" onClick={onClick}>
      <Bot aria-hidden="true" size={25} />
    </button>
  );
}
