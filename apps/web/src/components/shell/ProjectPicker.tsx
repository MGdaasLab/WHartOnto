import { useEffect, useId, useRef, useState, type KeyboardEvent } from 'react';
import { ChevronDown, Plus } from 'lucide-react';
import type { ProjectAccess } from '../../api/types';

export function ProjectPicker({
  projects,
  selectedProjectId,
  onProjectChange,
  onCreateProject
}: {
  projects: ProjectAccess[];
  selectedProjectId?: string;
  onProjectChange: (projectId: string) => void;
  onCreateProject?: () => void;
}) {
  const [isOpen, setIsOpen] = useState(false);
  const pickerRef = useRef<HTMLDivElement>(null);
  const listboxId = useId();
  const selectedProject = projects.find((project) => project.id === selectedProjectId);

  useEffect(() => {
    if (!isOpen) return;

    function handlePointerDown(event: PointerEvent) {
      if (!pickerRef.current?.contains(event.target as Node)) {
        setIsOpen(false);
      }
    }

    document.addEventListener('pointerdown', handlePointerDown);
    return () => document.removeEventListener('pointerdown', handlePointerDown);
  }, [isOpen]);

  function handleProjectSelect(projectId: string) {
    onProjectChange(projectId);
    setIsOpen(false);
  }

  function handleCreateProject() {
    onCreateProject?.();
    setIsOpen(false);
  }

  function handleTriggerKeyDown(event: KeyboardEvent<HTMLButtonElement>) {
    if (event.key === 'ArrowDown' || event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      setIsOpen(true);
    }
    if (event.key === 'Escape') {
      setIsOpen(false);
    }
  }

  return (
    <div className="project-picker" ref={pickerRef}>
      <span className="sr-only">当前项目</span>
      <button
        type="button"
        className="project-trigger"
        aria-label={`当前项目：${selectedProject?.name ?? '暂无项目'}`}
        aria-expanded={isOpen}
        aria-haspopup="listbox"
        aria-controls={isOpen ? listboxId : undefined}
        onClick={() => setIsOpen((open) => !open)}
        onKeyDown={handleTriggerKeyDown}
      >
        <span className="project-trigger-label">{selectedProject?.name ?? '暂无项目'}</span>
        <ChevronDown aria-hidden="true" className="project-trigger-icon" />
      </button>
      <select
        className="project-native-select"
        aria-label="当前项目"
        tabIndex={-1}
        value={selectedProjectId ?? ''}
        onChange={(event) => handleProjectSelect(event.target.value)}
      >
        {!projects.length && <option value="">暂无项目</option>}
        {projects.map((project) => (
          <option key={project.id} value={project.id}>
            {project.name}
          </option>
        ))}
      </select>
      {isOpen && (
        <div className="project-menu" role="listbox" id={listboxId} aria-label="当前项目">
          {projects.length ? (
            projects.map((project) => (
              <button
                type="button"
                key={project.id}
                className="project-option"
                role="option"
                aria-selected={project.id === selectedProjectId}
                onClick={() => handleProjectSelect(project.id)}
              >
                {project.name}
              </button>
            ))
          ) : (
            <span className="project-option project-option-empty" role="option" aria-selected="true">
              暂无项目
            </span>
          )}
          {onCreateProject && (
            <button type="button" className="project-option project-create-option" onClick={handleCreateProject}>
              <Plus aria-hidden="true" size={14} />
              新建项目
            </button>
          )}
        </div>
      )}
    </div>
  );
}
