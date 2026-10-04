UPDATE connector.supported_servers
SET show_in_console = true
WHERE id = 18
  AND name = 'LocalFile'
  AND show_in_console IS DISTINCT FROM true;
