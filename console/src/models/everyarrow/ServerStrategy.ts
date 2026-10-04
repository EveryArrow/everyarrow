type ServerStrategy = {
  id: number;
  name: string;
  path: string;
  type: 'read' | 'write';
  is_default: boolean;
  supported_server_id: number;
};

export default ServerStrategy;