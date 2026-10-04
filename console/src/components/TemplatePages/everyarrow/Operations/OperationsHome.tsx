import { getCurrentConsolePluginSurface } from '../../../../modules/consoleModules';
import Operations from './index';

export default function OperationsHome() {
  if (getCurrentConsolePluginSurface() === 'everyarrow-internal') return <Operations />;
  return <section className="p-6 bg-white text-slate-900"><h1 className="text-2xl font-semibold">Operations</h1><p className="mt-3">Select Billing History or Builder from the Operations menu. Release and registry execution tools are available in the internal Console only.</p></section>;
}
