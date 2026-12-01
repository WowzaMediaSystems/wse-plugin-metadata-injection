package com.wowza.wms.plugin.metadatainjection.amf;

import java.util.ArrayList;
import java.util.HashMap;

import com.wowza.wms.amf.AMFData;
import com.wowza.wms.amf.AMFDataArray;
import com.wowza.wms.amf.AMFDataItem;
import com.wowza.wms.amf.AMFDataList;
import com.wowza.wms.amf.AMFDataObj;
import com.wowza.wms.application.IApplicationInstance;
import com.wowza.wms.logging.WMSLogger;
import com.wowza.wms.logging.WMSLoggerFactory;
import com.wowza.wms.media.mp3.model.idtags.ID3Frames;

/** Top level converter that detects "wowza_converter" param, chooses converter and creates ID3 frames
 *
 * @author scott
 *
 */
public class AMFToID3Converter
{
	private static final Class<AMFToID3Converter> CLASS = AMFToID3Converter.class;
	private static final String CLASS_NAME = CLASS.getSimpleName();	
	private final WMSLogger logger;

	public static final String PROPNAME_CONVERT_ON_TEXT_DATA = "amfToID3ConversionOnTextData";
	private static final String EVENT_ON_TEXT_DATA = "onTextData";

	private AMFToID3BasicStringConverter basicStringConverter = null;
	private AMFToID3BasicJSONConverter basicJSONConverter = null;
	private int maxFailedConversionMessages = 20;
	private int countFailedConversionMessages = 0;
	private int maxVerboseConversionMessages = 20;
	private final boolean convertOnTextData;

	public AMFToID3Converter(IApplicationInstance appInstance)
	{
		this.logger = WMSLoggerFactory.getLoggerObj(CLASS, appInstance);
		this.convertOnTextData = appInstance.getProperties().getPropertyBoolean(PROPNAME_CONVERT_ON_TEXT_DATA, false);

		// Create all converters here
		// "basic_string"
		basicStringConverter = new AMFToID3BasicStringConverter(appInstance);
		basicStringConverter.setMaxVerboseConversionMessages(maxVerboseConversionMessages);

		basicJSONConverter = new AMFToID3BasicJSONConverter(appInstance);
		basicJSONConverter.setMaxVerboseConversionMessages(maxVerboseConversionMessages);
	}

	public void convertAMFDataListToID3(AMFDataList amfList, AMFToID3ConverterContext context, ID3Frames id3Frames)
	{
		try
		{
			IAMFToID3Converter converter = selectConverter(amfList);
			if (converter != null)
				converter.convertAMFDataListToID3(amfList, context, id3Frames);
		}
		catch (Exception e)
		{
			logFailedConversion(amfList, e);
		}
	}

	/**
	 * The string {@link #convertAMFDataListToID3} writes as the ID3 TXXX value for this event, or
	 * null when no converter handles it.
	 */
	public String convertAMFDataListToPayload(AMFDataList amfList)
	{
		try
		{
			IAMFToID3Converter converter = selectConverter(amfList);
			return converter != null ? converter.convertAMFDataListToPayload(amfList) : null;
		}
		catch (Exception e)
		{
			logFailedConversion(amfList, e);
			return null;
		}
	}

	private IAMFToID3Converter selectConverter(AMFDataList amfList)
	{
		// First object must be string identifying the type
		// Second object must be the object payload
		if (!hasCorrectStructure(amfList))
			return null;

		AMFDataObj payloadObj = amfList.getObject(1);

		// Get converter ID.  Some AMF data (ex. latency beacon) may not have it
		String converterID = null;
		String metaType = "unknown";
		try
		{
			converterID = payloadObj.get(AMFToID3BasicStringConverter.ID_WOWZA_CONVERTER).toString();
		}
		catch (Exception e)
		{

		}
		try
		{
			metaType = amfList.getString(0);

		}
		catch (Exception e)
		{

		}
		IAMFToID3Converter converter = getConverterByID(amfList, converterID);
		if (converter == null)
		{
			countFailedConversionMessages++;
			if (countFailedConversionMessages < maxFailedConversionMessages)
			{
				logger.warn("MetadataInjection:Unable to convert AMF data: No Converter found:" + metaType);
			}
		}
		return converter;
	}

	private void logFailedConversion(AMFDataList amfList, Exception e)
	{
		countFailedConversionMessages++;
		if (countFailedConversionMessages < maxFailedConversionMessages)
		{
			logger.error("MetadataInjection:Exception converting AMF data structure", e);
			logger.warn("MetadataInjection:Failed structure: " + AMFToDebugFormatter.amfToDebug(amfList)
					.replace('\n', '|'));
		}
	}

	public static boolean hasCorrectStructure(AMFDataList amfList)
	{
		if (amfList == null)
			return false;

		if (amfList.size() <= 1)
			return false;

		AMFData amfDataID = amfList.get(0);
		AMFData amfDataPayload = amfList.get(1);
		if (!(amfDataID instanceof AMFDataItem))
			return false;
		if (!(amfDataPayload instanceof AMFDataObj))
			return false;

		if (amfDataID.getType() != AMFData.DATA_TYPE_STRING)
			return false;

		if (amfDataPayload.getType() != AMFData.DATA_TYPE_OBJECT && amfDataPayload.getType() != AMFData.DATA_TYPE_MIXED_ARRAY)
			return false;

		return true;
	}

	private IAMFToID3Converter getConverterByID(AMFDataList amfList, String converterID)
	{
		if (converterID == null)
		{
			// Caption events carry no converter ID
			if (convertOnTextData && EVENT_ON_TEXT_DATA.equals(amfList.getString(0)))
				return basicJSONConverter;
		}
		else if (converterID.toLowerCase().equals(AMFToID3BasicStringConverter.WOWZA_CONVERTER_TYPE_BASIC_STRING))
		{
			return basicStringConverter;
		}
		else if (converterID.toLowerCase().equals(AMFToID3BasicJSONConverter.WOWZA_CONVERTER_TYPE_BASIC_JSON))
		{
			return basicJSONConverter;
		}
		else
		{

			logger.warn("MetadataInjection:No converter found for ID \"" + converterID + "\"");
		}

		return null;

	}

	public void setMaxFailedConversionMessages(int maxFailedConversionMessages)
	{
		this.maxFailedConversionMessages = maxFailedConversionMessages;
	}

	public void setMaxVerboseConversionMessages(int maxVerboseConversionMessages)
	{
		this.maxVerboseConversionMessages = maxVerboseConversionMessages;
		basicStringConverter.setMaxVerboseConversionMessages(maxVerboseConversionMessages);
		basicJSONConverter.setMaxVerboseConversionMessages(maxVerboseConversionMessages);
	}

	public static HashMap<String, Object> AMFObjtoJSON(AMFDataObj amfDataObj)
	{
		HashMap<String, Object> retVal = new HashMap<>();
		for (Object key : amfDataObj.getKeys())
		{
			AMFData amfData = amfDataObj.get(key.toString());
			Object value = AMFDataItemToObject(amfData);
			retVal.put(key.toString(), value);
		}
		return retVal;
	}

	private static Object AMFDataItemToObject(AMFData amfData)
	{
		Object retVal = null;
		if (amfData.getType() == AMFData.DATA_TYPE_STRING)
		{
			retVal = amfData.toString();
		}
		else if (amfData.getType() == AMFData.DATA_TYPE_NUMBER)
		{
			retVal = amfData.getValue();
		}
		else if (amfData.getType() == AMFData.DATA_TYPE_BOOLEAN)
		{
			retVal = amfData.getValue();
		}
		else if (amfData.getType() == AMFData.DATA_TYPE_DATE)
		{
			retVal = amfData.getValue();
		}
		else if (amfData.getType() == AMFData.DATA_TYPE_OBJECT)
		{
			retVal = AMFObjtoJSON((AMFDataObj)amfData);
		}
		else if (amfData.getType() == AMFData.DATA_TYPE_ARRAY)
		{
			int size = ((AMFDataArray)amfData).size();
			retVal = new ArrayList();
			for (int i = 0; i < size; i++)
			{
				((ArrayList)retVal).add(AMFDataItemToObject(((AMFDataArray)amfData).get(i)));
			}
		}
		return retVal;
	}
}
