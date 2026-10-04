import { Tabs, TabsContent, TabsList, TabsTrigger } from '../../../../tabs';
import InstanceTab from './InstanceTab';
import AverageTab from './AverageTab';
import TrendingTab from './TrendingTab';
import '../../../../../css/custom-tab-panel.css';

const tabData = [
  { title: 'Instance', component: InstanceTab },
  { title: 'Average', component: AverageTab },
  { title: 'Trending', component: TrendingTab },
];

const PerchDashboard = () => {
  return (
    <div className="p-4">
      <Tabs id="tabpanel-container" defaultValue={tabData[0].title}>
        <TabsList>
          {tabData.map(({ title }) => <TabsTrigger key={title} value={title}>{title}</TabsTrigger>)}
        </TabsList>
        {tabData.map(({ title, component: Component }) => (
          <TabsContent key={title} value={title}><Component /></TabsContent>
        ))}
      </Tabs>
    </div>
  );
};

export default PerchDashboard;
