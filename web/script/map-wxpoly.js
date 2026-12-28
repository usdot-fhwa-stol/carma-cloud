import {oMap, oPopup, setCursor, switchListener, resetMode, switchMode, 
	carmaclPopupPos, addCtrlSources, removeCtrlSources, setMode, nMode, MODES} from './map.js';

function carmaclStartWx()
{
	if ($('#dlgEdit').dialog('isOpen') || $('#dlgDelete').dialog('isOpen'))
		return;
	if (nMode !== MODES.nohandlers && nMode !== MODES.wxpoly)
		switchMode();
	if (nMode === MODES.wxpoly)
	{
		resetMode();
		oMap.setPaintProperty('w-line', 'line-opacity', 0);
		oMap.setPaintProperty('w-poly', 'fill-opacity', 0);
		return;
	}
	resetMode();
	setMode(MODES.wxpoly);
	setCursor('crosshair');
	oMap.on('click', carmaclFirstWx);
	oMap.on('mousemove', carmaclPopupPos);
	oPopup.setHTML('Left-click<br>Top left corner').addTo(oMap);
}


function carmaclFirstWx({target, lngLat, point})
{
	let oLayer = oMap.getSource('weather-line');
	if (oLayer !== undefined)
	{
		let oData = oLayer._data;
		oData.geometry.coordinates = [[lngLat.lng, lngLat.lat], [lngLat.lng, lngLat.lat], [lngLat.lng, lngLat.lat], [lngLat.lng, lngLat.lat], [lngLat.lng, lngLat.lat]];
		oLayer.setData(oData);
		oMap.setPaintProperty('w-poly', 'fill-opacity', 0);
		oMap.setPaintProperty('w-line', 'line-opacity', 1);
		setCursor('nwse-resize');
		oMap.on('mousemove', carmaclUpdateWx);
		switchListener('click', carmaclFirstWx, carmaclEndWx);
		oPopup.setHTML('Left-click<br>Bottom right corner');
	}
}


function carmaclUpdateWx({target, lngLat, point})
{
	let oLayer = oMap.getSource('weather-line');
	if (oLayer !== undefined)
	{
		let oData = oLayer._data;
		let oTL = oData.geometry.coordinates[0];
		oData.geometry.coordinates[1] = [lngLat.lng, oTL[1]];
		oData.geometry.coordinates[2] = [lngLat.lng, lngLat.lat];
		oData.geometry.coordinates[3] = [oTL[0], lngLat.lat];
		oLayer.setData(oData);
	}
}


function carmaclEndWx({target, lngLat, point})
{
	let oWeatherLine = oMap.getSource('weather-line');
	if (oWeatherLine !== undefined)
	{
		let oWeatherPoly = oMap.getSource('weather-polygon');
		{
			let aRing = [];
			for (let aPt of oWeatherLine._data.geometry.coordinates.values())
				aRing.push(aPt);

			let oData = oWeatherPoly._data;
			oData.geometry.coordinates = [aRing];
			oWeatherPoly.setData(oData);
			
			oMap.setPaintProperty('w-poly', 'fill-opacity', 0.5);
			oMap.setPaintProperty('w-line', 'line-opacity', 0);
			resetMode();
			$.ajax(
			{
				url: '/api/wxpoly',
				data: {'token': sessionStorage.token, 'bbox': aRing[3][0].toFixed(7) + ',' + aRing[3][1].toFixed(7)+ ',' + aRing[1][0].toFixed(7) + ',' + aRing[1][1].toFixed(7)},
				type: 'POST'
			}).done(weatherpolySuccess).fail(weatherpolyFail).always(function()
			{
				setTimeout(function() 
				{
					oMap.setPaintProperty('w-line', 'line-opacity', 0);
					oMap.setPaintProperty('w-poly', 'fill-opacity', 0);	
				}, 2000);
			});
		}
	}
}


function weatherpolySuccess(oData, sStatus, oJqXHR)
{
	removeCtrlSources();
	addCtrlSources();
}


function weatherpolyFail(oJqXHR)
{
	if (oJqXHR.status === 401) // session expired or missing
	{
		alert('Your session has expired. The speed limit was not reduced. Log in and draw the weather area again.');
		document.location = '/'; // redirect to login
		return;
	}
	alert('Failed to reduce the speed limit for the weather area. Try again later.');
}

export {carmaclStartWx};
