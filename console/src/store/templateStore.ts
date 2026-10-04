import { create } from 'zustand';
import { TemplateModel } from '../models/TemplateModel';

type State = {
  templates: TemplateModel[];
  selectedTemplate: TemplateModel;
};

type Actions = {
  updateTemplates: (templates: TemplateModel[]) => void;
  updateSelectedTemplate: (template: TemplateModel) => void;
};

export const useTemplateStore = create<State & Actions>((set) => ({
  templates: [],
  selectedTemplate: {},
  updateTemplates: (templates) => set(() => ({ templates })),
  updateSelectedTemplate: (template) =>
    set(() => ({ selectedTemplate: template })),
}));
