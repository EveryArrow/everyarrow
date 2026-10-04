import { useRef, useState } from 'react';
import { Textarea } from '../../../../textarea';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '../../../../tabs';
import { Card, CardContent } from '../../../../card';
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '../../../../select';
import type { Field } from '../../../../../models/everyarrow/Field';
import { functions, functionCategories } from './deal-functions';

interface ExpressionEditorProps {
  sourceFields: Field[];
  expression: string;
  onExpressionChange: (expression: string) => void;
}

export function ExpressionEditor({
  sourceFields,
  expression,
  onExpressionChange,
}: ExpressionEditorProps) {
  const textareaRef = useRef<HTMLTextAreaElement>(null);
  const [activeTab, setActiveTab] = useState<'fields' | 'functions'>('fields');

  const [activeFunctionCategory, setActiveFunctionCategory] = useState(
    functionCategories[0]
  );

  const insertAtCursor = (text: string) => {
    if (textareaRef.current) {
      const textarea = textareaRef.current;
      const start = textarea.selectionStart;
      const end = textarea.selectionEnd;
      const newExpression =
        expression.substring(0, start) + text + expression.substring(end);
      onExpressionChange(newExpression);

      // Set cursor position after the inserted text
      setTimeout(() => {
        textarea.focus();
        textarea.setSelectionRange(start + text.length, start + text.length);
      }, 0);
    } else {
      onExpressionChange(expression + text);
    }
  };

  return (
    <div className="md:flex md:gap-4" style={{ height: '350px' }}>
      <div className="md:flex-1 flex flex-col">
        <div className="flex flex-col h-full">
          <div className="flex-1 overflow-y-auto p-2">
            <Textarea
              id="expression"
              ref={textareaRef}
              placeholder="Build your transformation expression here"
              value={expression}
              onChange={(e) => onExpressionChange(e.target.value)}
              className="resize-none w-full min-h-[200px] h-full"
              style={{ height: '260px' }}
            />
          </div>
        </div>
      </div>

      <div className="md:w-[350px] flex flex-col">
        <Tabs
          value={activeTab}
          onValueChange={(tab) => setActiveTab(tab as 'fields' | 'functions')}
        >
          <TabsList className="w-full bg-gray-100">
            <TabsTrigger
              value="fields"
              className="flex-1 data-[state=active]:bg-primary data-[state=active]:text-white"
            >
              Source Fields
            </TabsTrigger>
            <TabsTrigger
              value="functions"
              className="flex-1 data-[state=active]:bg-primary data-[state=active]:text-white"
            >
              Functions
            </TabsTrigger>
          </TabsList>
          <TabsContent value="fields" className="flex-1 h-full">
            <div
              className="space-y-2 flex flex-col min-w-full overflow-y-auto"
              style={{ maxHeight: '260px' }}
            >
              {sourceFields.map((field) => (
                <button
                  key={field.name}
                  type="button"
                  onClick={() => insertAtCursor(field.name)}
                  title={`Insert ${field.name}`}
                  className="w-full text-left rounded-lg border border-gray-200 bg-white hover:bg-primary/10 transition-colors px-4 py-3 shadow-sm group"
                  style={{ cursor: 'pointer' }}
                >
                  <div className="flex flex-col items-start">
                    <span className="font-semibold text-base text-primary group-hover:underline">
                      {field.name}
                    </span>
                    <span className="font-mono text-xs text-gray-700 group-hover:text-primary-700 mt-1">
                      {field.dataType}
                    </span>
                  </div>
                </button>
              ))}
            </div>
          </TabsContent>
          <TabsContent value="functions" className="flex-1 h-full">
            <Card className="h-full flex flex-col">
              <CardContent className="p-2 flex-1 flex flex-col">
                <div
                  className="h-full overflow-y-auto"
                  style={{ maxHeight: '260px' }}
                >
                  <div className="mb-2 px-2">
                    <label className="block text-sm font-medium mb-1">
                      Category
                    </label>
                    <Select
                      value={activeFunctionCategory}
                      onValueChange={setActiveFunctionCategory}
                    >
                      <SelectTrigger className="w-full">
                        <SelectValue />
                      </SelectTrigger>
                      <SelectContent>
                        {functionCategories.map((category) => (
                          <SelectItem key={category} value={category}>
                            {category.charAt(0).toUpperCase() +
                              category.slice(1)}
                          </SelectItem>
                        ))}
                      </SelectContent>
                    </Select>
                  </div>
                  <div className="space-y-2 flex flex-col min-w-full">
                    {functions[
                      activeFunctionCategory as keyof typeof functions
                    ].map((func) => (
                      <button
                        key={func.name}
                        type="button"
                        onClick={() => insertAtCursor(`${func.name}()`)}
                        title={func.description}
                        className="w-full text-left rounded-lg border border-gray-200 bg-white hover:bg-primary/10 transition-colors px-4 py-3 shadow-sm group"
                        style={{ cursor: 'pointer' }}
                      >
                        <div className="flex flex-col items-start">
                          <span className="font-semibold text-base text-primary group-hover:underline">
                            {func.name}
                          </span>
                          <span className="font-mono text-xs text-gray-700 group-hover:text-primary-700 mt-1">
                            {func.syntax}
                          </span>
                          <span className="text-xs text-gray-500 mt-1">
                            {func.description}
                          </span>
                        </div>
                      </button>
                    ))}
                  </div>
                </div>
              </CardContent>
            </Card>
          </TabsContent>
        </Tabs>
      </div>
    </div>
  );
}
