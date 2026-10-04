import { useEffect, useRef } from 'react';
import { Bold, Code2, Italic, Link, List, ListOrdered, Quote, Redo2, Underline, Undo2 } from 'lucide-react';
import { Button } from './everyarrow-controls';
import { cn } from '../utils';

interface HtmlEditorProps {
  className?: string;
  value?: string;
  defaultValue?: string;
  update?: (newValue: string) => void;
  onValueChanged?: (event: { value: string }) => void;
  mediaResizingEnabled?: boolean;
  multilineEnabled?: boolean;
  fontSizes?: string[];
  fontNames?: string[];
  height?: number | string;
  width?: number | string;
  placeholder?: string;
}

const commands = [
  ['undo', Undo2, 'Undo'],
  ['redo', Redo2, 'Redo'],
  ['bold', Bold, 'Bold'],
  ['italic', Italic, 'Italic'],
  ['underline', Underline, 'Underline'],
  ['insertOrderedList', ListOrdered, 'Numbered list'],
  ['insertUnorderedList', List, 'Bulleted list'],
  ['formatBlock', Quote, 'Block quote', 'blockquote'],
  ['formatBlock', Code2, 'Code block', 'pre'],
] as const;

function HtmlEditor({ className, value, defaultValue = '', update, onValueChanged, height = 300, width = '100%', placeholder }: HtmlEditorProps) {
  const editorRef = useRef<HTMLDivElement>(null);
  const currentValue = value ?? defaultValue;

  useEffect(() => {
    if (editorRef.current && editorRef.current.innerHTML !== currentValue) {
      editorRef.current.innerHTML = currentValue;
    }
  }, [currentValue]);

  const emitChange = () => {
    const html = editorRef.current?.innerHTML ?? '';
    update?.(html);
    onValueChanged?.({ value: html });
  };

  const execute = (command: string, argument?: string) => {
    editorRef.current?.focus();
    document.execCommand(command, false, argument);
    emitChange();
  };

  const addLink = () => {
    const href = window.prompt('Link URL');
    if (href) execute('createLink', href);
  };

  return (
    <div className={cn('overflow-hidden rounded-md border border-slate-300 bg-white', className)} style={{ width }}>
      <div className="flex flex-wrap gap-1 border-b border-slate-200 bg-slate-50 p-2" role="toolbar" aria-label="Text formatting">
        {commands.map(([command, Icon, label, argument]) => (
          <Button key={`${command}-${argument ?? ''}`} type="button" stylingMode="text" hint={label} aria-label={label} onMouseDown={(event) => event.preventDefault()} onClick={() => execute(command, argument)}>
            <Icon className="h-4 w-4" aria-hidden="true" />
          </Button>
        ))}
        <Button type="button" stylingMode="text" hint="Insert link" aria-label="Insert link" onClick={addLink}>
          <Link className="h-4 w-4" aria-hidden="true" />
        </Button>
      </div>
      <div ref={editorRef} contentEditable suppressContentEditableWarning role="textbox" aria-multiline="true" aria-label={placeholder ?? 'Rich text editor'} data-placeholder={placeholder} className="min-h-40 overflow-auto p-3 text-left outline-none empty:before:pointer-events-none empty:before:text-slate-400 empty:before:content-[attr(data-placeholder)]" style={{ height }} onInput={emitChange} />
    </div>
  );
}

export default HtmlEditor;
