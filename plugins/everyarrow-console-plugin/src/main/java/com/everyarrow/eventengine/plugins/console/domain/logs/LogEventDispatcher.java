package com.everyarrow.eventengine.plugins.console.domain.logs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Dispatches incoming log events from TCP socket server to registered listeners.
 * Maintains a registry of active listeners keyed by pipeline execution ID.
 * Thread-safe for concurrent access from multiple socket connections.
 */
public class LogEventDispatcher {
    private static final Logger logger = LoggerFactory.getLogger(LogEventDispatcher.class);
    
    // Map: pipelineExecutionId -> List of listeners
    private final ConcurrentHashMap<String, CopyOnWriteArrayList<LogEventListener>> listeners;
    
    public LogEventDispatcher() {
        this.listeners = new ConcurrentHashMap<>();
    }
    
    /**
     * Registers a listener for a specific pipeline execution.
     * Multiple listeners can be registered for the same pipeline execution.
     *
     * @param pipelineExecutionId the pipeline execution ID to listen for
     * @param listener            the listener to register
     */
    public void registerListener(String pipelineExecutionId, LogEventListener listener) {
        listeners.computeIfAbsent(pipelineExecutionId, k -> new CopyOnWriteArrayList<>())
                 .add(listener);
        logger.debug("Registered listener for pipelineExecutionId: {} (total listeners: {})", 
                    pipelineExecutionId, getListenerCount(pipelineExecutionId));
    }
    
    /**
     * Unregisters a listener for a specific pipeline execution.
     * Cleans up the entry if no listeners remain.
     *
     * @param pipelineExecutionId the pipeline execution ID
     * @param listener            the listener to unregister
     */
    public void unregisterListener(String pipelineExecutionId, LogEventListener listener) {
        CopyOnWriteArrayList<LogEventListener> listenerList = listeners.get(pipelineExecutionId);
        if (listenerList != null) {
            listenerList.remove(listener);
            if (listenerList.isEmpty()) {
                listeners.remove(pipelineExecutionId);
                logger.debug("Removed empty listener list for pipelineExecutionId: {}", pipelineExecutionId);
            } else {
                logger.debug("Unregistered listener for pipelineExecutionId: {} (remaining: {})", 
                            pipelineExecutionId, listenerList.size());
            }
        }
    }
    
    /**
     * Dispatches a log event to all registered listeners for the pipeline execution.
     * Errors in individual listeners are caught and logged but don't affect other listeners.
     *
     * @param orchestrationId     the orchestration ID
     * @param groupExecutionId    the group execution ID
     * @param pipelineMetadataId  the pipeline metadata ID
     * @param pipelineExecutionId the pipeline execution ID
     * @param logMessage          the log message to dispatch
     */
    public void dispatchLogEvent(String orchestrationId, String groupExecutionId,
                                  String pipelineMetadataId, String pipelineExecutionId,
                                  String logMessage) {
        CopyOnWriteArrayList<LogEventListener> listenerList = listeners.get(pipelineExecutionId);
        if (listenerList != null && !listenerList.isEmpty()) {
            logger.trace("Dispatching log event to {} listeners for pipeline: {}", 
                        listenerList.size(), pipelineExecutionId);
            
            for (LogEventListener listener : listenerList) {
                try {
                    listener.onLogEvent(orchestrationId, groupExecutionId, 
                                       pipelineMetadataId, pipelineExecutionId, logMessage);
                } catch (Exception e) {
                    logger.error("Error dispatching log event to listener for pipeline {}", 
                                pipelineExecutionId, e);
                }
            }
        } else {
            logger.trace("No listeners registered for pipelineExecutionId: {}", pipelineExecutionId);
        }
    }
    
    /**
     * Gets the number of listeners for a specific pipeline execution.
     *
     * @param pipelineExecutionId the pipeline execution ID
     * @return the number of registered listeners
     */
    public int getListenerCount(String pipelineExecutionId) {
        CopyOnWriteArrayList<LogEventListener> listenerList = listeners.get(pipelineExecutionId);
        return listenerList != null ? listenerList.size() : 0;
    }
    
    /**
     * Gets the total count of active listeners across all pipeline executions.
     * Useful for monitoring and debugging.
     *
     * @return the total number of active listeners
     */
    public int getTotalListenerCount() {
        return listeners.values().stream().mapToInt(List::size).sum();
    }
    
    /**
     * Gets the number of pipeline executions being monitored.
     *
     * @return the number of pipeline executions with active listeners
     */
    public int getMonitoredPipelineCount() {
        return listeners.size();
    }
}
