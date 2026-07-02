/*
METADATA
{
    "name": "baidu_map",
    "description": { "zh": "graphtoolset，AOI（）datagetinterface。viagraphAPI，supportperAOIedge，based on，informationsystemapponandnullbetweendata。", "en": "A Baidu Maps toolkit that provides AOI (Area of Interest) data access. It supports querying AOI boundary coordinates by geographic range and location-based route planning, useful for GIS development and spatial data analysis." },
    "enabledByDefault": true,
    "tools": [
        {
            "name": "search_aoi",
            "description": { "zh": "graph(AOI)information", "en": "Search AOI (Area of Interest) information from Baidu Maps." },
            "parameters": [
                {
                    "name": "keyword",
                    "description": { "zh": "offkey，e.g.、smallnameetc.", "en": "Search keyword, e.g. mall name, residential community name, etc." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "city_name",
                    "description": { "zh": "name，e.g.''，defaultall", "en": "City name, e.g. ''. Defaults to nationwide." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "planRoute",
            "description": { "zh": "can，fromcurrentto，concurrencyback、step、type。", "en": "Smart route planning from current location to a destination, returning driving/walking/transit plans in parallel." },
            "parameters": [
                {
                    "name": "destination",
                    "description": { "zh": "name", "en": "Destination name." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "city_name",
                    "description": { "zh": "name，", "en": "City name to help resolve the destination (optional)." },
                    "type": "string",
                    "required": false
                }
            ]
        },
    ]
}
*/
const baiduMap = (function () {
    const CITY_CODES = {
        "": "131",
        "up": "289",
        "": "257",
        "deep": "340",
        "": "179",
        "": "315",
        "": "218",
        "doneall": "75",
        "": "132",
        "": "233",
        "all": "1" // defaultvalue
    };
    const HEADERS = {
        'Accept': 'text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7',
        'Accept-Language': 'zh-CN,zh;q=0.9,en;q=0.8,en-GB;q=0.7,en-US;q=0.6',
        'Cache-Control': 'no-cache',
        'Connection': 'keep-alive',
        'Host': 'map.baidu.com',
        'Pragma': 'no-cache',
        'Sec-Fetch-Dest': 'document',
        'Sec-Fetch-Mode': 'navigate',
        'Sec-Fetch-Site': 'none',
        'Sec-Fetch-User': '?1',
        'Upgrade-Insecure-Requests': '1',
        'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36 Edg/136.0.0.0',
        'sec-ch-ua': '"Chromium";v="136", "Microsoft Edge";v="136", "Not.A/Brand";v="99"',
        'sec-ch-ua-mobile': '?0',
        'sec-ch-ua-platform': '"Windows"',
        'Referer': 'https://map.baidu.com/'
    };
    const LOG_LEVELS = {
        NONE: 0, // notoutputlog
        ERROR: 1, // onlyoutputerrorinformation
        WARN: 2, // outputwarninganderror
        INFO: 3, // outputnormalinformation、warninganderror
        DEBUG: 4, // outputdebuginformation、normalinformation、warninganderror
        TRACE: 5 // outputlog，includingtraceinformation
    };
    let currentLogLevel = LOG_LEVELS.INFO;
    /**
     */
    function setLogLevel(level) {
        if (level >= LOG_LEVELS.NONE && level <= LOG_LEVELS.TRACE) {
            currentLogLevel = level;
        }
    }
    /**
     */
    function logger(level, message, data) {
        if (level > currentLogLevel)
            return;
        const levelNames = {
            [LOG_LEVELS.ERROR]: '[ERROR]',
            [LOG_LEVELS.WARN]: '[WARN]',
            [LOG_LEVELS.INFO]: '[INFO]',
            [LOG_LEVELS.DEBUG]: '[DEBUG]',
            [LOG_LEVELS.TRACE]: '[TRACE]'
        };
        const levelName = levelNames[level] || '[UNKNOWN]';
        const timestamp = new Date().toISOString();
        const logMessage = `${timestamp} ${levelName} ${message}`;
        console.log(logMessage);
    }
    /**
     */
    function encodeURIComponentSafe(str) {
        try {
            return encodeURIComponent(str);
        }
        catch (e) {
            logger(LOG_LEVELS.ERROR, `encodefailed:`, e);
            return str;
        }
    }
    /**
     */
    async function httpGet(url) {
        try {
            const client = createHttpClient();
            const response = await client.get(url, HEADERS);
            if (!response.isSuccessful()) {
                throw new Error(`request failed: ${response.statusCode} ${response.statusMessage}`);
            }
            try {
                const jsonResponse = response.json();
                return jsonResponse;
            }
            catch (e) {
                logger(LOG_LEVELS.ERROR, `parseJSONfailed:`, e);
                return response.content;
            }
        }
        catch (e) {
            logger(LOG_LEVELS.ERROR, `requesterror:`, e);
            throw e;
        }
    }
    /**
     */
    async function search_aoi(params) {
        try {
            // parametersprocess
            const keyword = params.keyword;
            if (!keyword) {
                throw new Error("offkeynotcanfornull");
            }
            let cityCode = "1"; // defaultall
            if (params.city_name) {
                cityCode = await getCityCode(params.city_name);
                logger(LOG_LEVELS.DEBUG, ` "${params.city_name}" pairencode:`, cityCode);
            }
            const encodedKeyword = encodeURIComponentSafe(keyword);
            const url = `https://map.baidu.com/?newmap=1&qt=s&da_src=searchBox.button&wd=${encodedKeyword}&c=${cityCode}`;
            logger(LOG_LEVELS.INFO, `AOI: ${keyword}, name: ${params.city_name || 'all'}`);
            const result = await httpGet(url);
            const dataContent = (result === null || result === void 0 ? void 0 : result.content) || [];
            if (!dataContent || dataContent.length === 0) {
                logger(LOG_LEVELS.INFO, `resultfornullorformatnot`);
                return {
                    success: true,
                    keyword: keyword,
                    city_name: params.city_name,
                    total: 0,
                    aois: []
                };
            }
            const potentialAois = dataContent.map((item) => {
                var _a, _b, _c, _d, _e, _f, _g, _h, _j, _k, _l, _m, _o, _p, _q, _r, _s, _t, _u, _v, _w, _x, _y, _z, _0, _1, _2, _3, _4, _5, _6, _7, _8, _9, _10, _11;
                const uid = item.uid || "";
                const name = item.name || (item.alias) || "";
                const address = item.addr || "";
                const area_name = item.area_name;
                const phone = item.tel;
                let type = "";
                if (item.cla && Array.isArray(item.cla) && item.cla.length > 0) {
                    type = item.cla.map(cla => cla[1]).join(", ");
                }
                const detail_type = item.std_tag;
                const tags = item.di_tag;
                let rating = undefined;
                let comment_count = undefined;
                const overallRating = item.overall_rating || ((_b = (_a = item.ext) === null || _a === void 0 ? void 0 : _a.detail_info) === null || _b === void 0 ? void 0 : _b.overall_rating);
                if (overallRating) {
                    rating = parseFloat(overallRating);
                }
                const commentNum = (_d = (_c = item.ext) === null || _c === void 0 ? void 0 : _c.detail_info) === null || _d === void 0 ? void 0 : _d.comment_num;
                if (commentNum) {
                    comment_count = parseInt(commentNum, 10);
                }
                let price = undefined;
                let ticket_info = undefined;
                if ((_f = (_e = item.ext) === null || _e === void 0 ? void 0 : _e.detail_info) === null || _f === void 0 ? void 0 : _f.price) {
                    price = item.ext.detail_info.price;
                }
                if ((_h = (_g = item.ext) === null || _g === void 0 ? void 0 : _g.detail_info) === null || _h === void 0 ? void 0 : _h.dk_ticket) {
                    const ticketData = item.ext.detail_info.dk_ticket;
                    ticket_info = {
                        title: ticketData.title,
                        price: ticketData.price,
                        market_price: ticketData.marketprice,
                        sold_info: ticketData.sold_info,
                        booking_tags: ticketData.bookingTimeTag || [],
                        ticket_type: ticketData.ticket_type_name
                    };
                }
                let opening_hours = undefined;
                let opening_hours_detail = undefined;
                if ((_k = (_j = item.business_time) === null || _j === void 0 ? void 0 : _j.data) === null || _k === void 0 ? void 0 : _k[0]) {
                    const timeData = item.business_time.data[0];
                    opening_hours = (_l = timeData.business_time_text) === null || _l === void 0 ? void 0 : _l.common;
                    opening_hours_detail = {
                        common_hours: (_m = timeData.business_time_text) === null || _m === void 0 ? void 0 : _m.common,
                        festival_hours: (_o = timeData.business_time_text) === null || _o === void 0 ? void 0 : _o.festival,
                        detailed_schedule: timeData.common || [],
                        festival_schedule: timeData.festival || {}
                    };
                }
                let rankings = [];
                if ((_r = (_q = (_p = item.ext) === null || _p === void 0 ? void 0 : _p.detail_info) === null || _q === void 0 ? void 0 : _q.bangdan_head) === null || _r === void 0 ? void 0 : _r.ranking_show) {
                    rankings = item.ext.detail_info.bangdan_head.ranking_show.map((rank) => ({
                        name: rank.ranking,
                        rank: rank.rank_s,
                        score: rank.score,
                        short_name: rank.short_name,
                        type: rank.ranking_type
                    }));
                }
                let events = [];
                if ((_t = (_s = item.ext) === null || _s === void 0 ? void 0 : _s.detail_info) === null || _t === void 0 ? void 0 : _t.event_notice) {
                    events.push({
                        title: item.ext.detail_info.event_notice.title,
                        content: item.ext.detail_info.event_notice.content,
                        img_url: item.ext.detail_info.event_notice.img_url,
                        start_end: item.ext.detail_info.event_notice.start_end
                    });
                }
                const shop_hours_simple = item.shop_hours_simple;
                const photo_count = ((_v = (_u = item.ext) === null || _u === void 0 ? void 0 : _u.detail_info) === null || _v === void 0 ? void 0 : _v.photo_num) ? parseInt(item.ext.detail_info.photo_num, 10) : undefined;
                const has_indoor_map = ((_x = (_w = item.ext) === null || _w === void 0 ? void 0 : _w.detail_info) === null || _x === void 0 ? void 0 : _x.indoor_map) === '1';
                let has_street_view = false;
                let street_view_info = undefined;
                if (typeof item.pano === 'string' && item.pano) {
                    const firstPano = item.pano.split(';')[0];
                    const panoParts = firstPano.split(',');
                    if (panoParts.length >= 2 && panoParts[0]) {
                        has_street_view = true;
                        street_view_info = {
                            pid: panoParts[0],
                            heading: parseInt(panoParts[1] || '0', 10)
                        };
                    }
                }
                let lng = 0, lat = 0;
                if (item.ext && item.ext.detail_info && item.ext.detail_info.point) {
                    lng = parseFloat(item.ext.detail_info.point.x);
                    lat = parseFloat(item.ext.detail_info.point.y);
                }
                else if (item.x && item.y) {
                    lng = parseFloat(item.x);
                    lat = parseFloat(item.y);
                }
                else if (item.point && item.point.x && item.point.y) {
                    lng = parseFloat(item.point.x);
                    lat = parseFloat(item.point.y);
                }
                const hasGeoData = !!((item.geo && item.geo.length > 0) ||
                    (item.ext && item.ext.detail_info && item.ext.detail_info.guoke_geo && item.ext.detail_info.guoke_geo.geo) ||
                    item.geo_type == 2);
                const additional_info = {};
                if ((_z = (_y = item.ext) === null || _y === void 0 ? void 0 : _y.detail_info) === null || _z === void 0 ? void 0 : _z.aoi_src_id)
                    additional_info['aoi_src_id'] = item.ext.detail_info.aoi_src_id;
                if ((_1 = (_0 = item.ext) === null || _0 === void 0 ? void 0 : _0.detail_info) === null || _1 === void 0 ? void 0 : _1.navi_update_time)
                    additional_info['navi_update_time'] = item.ext.detail_info.navi_update_time;
                if ((_3 = (_2 = item.ext) === null || _2 === void 0 ? void 0 : _2.detail_info) === null || _3 === void 0 ? void 0 : _3.official_url)
                    additional_info['official_url'] = item.ext.detail_info.official_url;
                if ((_5 = (_4 = item.ext) === null || _4 === void 0 ? void 0 : _4.detail_info) === null || _5 === void 0 ? void 0 : _5.is_reservable)
                    additional_info['is_reservable'] = item.ext.detail_info.is_reservable === '1';
                if ((_7 = (_6 = item.ext) === null || _6 === void 0 ? void 0 : _6.detail_info) === null || _7 === void 0 ? void 0 : _7.areaid)
                    additional_info['area_id'] = item.ext.detail_info.areaid;
                if ((_9 = (_8 = item.ext) === null || _8 === void 0 ? void 0 : _8.detail_info) === null || _9 === void 0 ? void 0 : _9.entrance_price)
                    additional_info['entrance_price'] = item.ext.detail_info.entrance_price;
                if ((_11 = (_10 = item.ext) === null || _10 === void 0 ? void 0 : _10.detail_info) === null || _11 === void 0 ? void 0 : _11.free)
                    additional_info['is_free'] = item.ext.detail_info.free;
                const detailUrl = uid ? `https://map.baidu.com/?qt=ext&uid=${uid}` : "";
                return Object.assign({ uid: uid, name: name, address: address, area_name: area_name, phone: phone, tags: tags, detail_type: detail_type, rating: rating, comment_count: comment_count, price: price, ticket_info: ticket_info, opening_hours: opening_hours, opening_hours_detail: opening_hours_detail, shop_hours_simple: shop_hours_simple, photo_count: photo_count, has_street_view: has_street_view, street_view_info: street_view_info, has_indoor_map: has_indoor_map, rankings: rankings, events: events, type: type, has_geo_data: hasGeoData, center: {
                        lng: lng,
                        lat: lat
                    }, detail_url: detailUrl, additional_info: additional_info }, (currentLogLevel >= LOG_LEVELS.DEBUG ? {
                    raw_data: {
                        uid: item.uid,
                        name: item.name,
                        addr: item.addr,
                        x: item.x,
                        y: item.y,
                        geo_type: item.geo_type
                    }
                } : {}));
            });
            logger(LOG_LEVELS.DEBUG, `to${potentialAois.length}AOIresult`);
            return {
                success: true,
                keyword: keyword,
                city_name: params.city_name,
                total: potentialAois.length,
                aois: potentialAois
            };
        }
        catch (error) {
            logger(LOG_LEVELS.ERROR, `[search_aoi] error:`, error);
            logger(LOG_LEVELS.ERROR, `errorheapstack:`, error.stack);
            return {
                success: false,
                message: `AOIfailed: ${error.message}`,
                keyword: params.keyword,
                city_name: params.city_name,
                total: 0,
                aois: []
            };
        }
    }
    /**
     */
    async function get_aoi_boundary(params) {
        try {
            const uid = params.uid;
            if (!uid) {
                throw new Error("AOIUIDnotcanfornull");
            }
            const url = `https://map.baidu.com/?qt=ext&uid=${uid}`;
            logger(LOG_LEVELS.INFO, `getAOIedge: ${uid}`);
            const result = await httpGet(url);
            logger(LOG_LEVELS.DEBUG, `AOIedgeresultend:`, Object.keys(result || {}));
            if (!result || !result.content || (Array.isArray(result.content) && result.content.length === 0)) {
                return {
                    success: false,
                    message: "nottoAOIedgedata",
                    uid: uid
                };
            }
            const content = (Array.isArray(result.content) ? result.content[0] : result.content);
            if (!content) {
                return {
                    success: false,
                    message: "AOIcontentdatafornull",
                    uid: uid
                };
            }
            let geoData = content.geo;
            if (!geoData && content.ext && content.ext.geo) {
                geoData = content.ext.geo;
            }
            else if (!geoData && content.geodata) {
                geoData = content.geodata;
            }
            else if (!geoData && content.guoke_geo && content.guoke_geo.geo) {
                geoData = content.guoke_geo.geo;
            }
            let boundary = [];
            if (typeof geoData === 'string') {
                // format: "4|12957496.191084,4826145.210198;12958713.912140,4828039.128871|1-12957512.1751599,4827980.8872594,..."
                try {
                    const parts = geoData.split('|');
                    if (parts.length >= 3) {
                        const boundaryPart = parts[2];
                        const coordinatePairs = boundaryPart.split(',');
                        for (let i = 0; i < coordinatePairs.length - 1; i += 2) {
                            const lng = parseFloat(coordinatePairs[i]);
                            const lat = parseFloat(coordinatePairs[i + 1]);
                            if (!isNaN(lng) && !isNaN(lat)) {
                                boundary.push({ lng, lat });
                            }
                        }
                        logger(LOG_LEVELS.DEBUG, `fromgeostringparseto${boundary.length}edge`);
                    }
                }
                catch (e) {
                    logger(LOG_LEVELS.ERROR, `parsegeostringfailed:`, e);
                }
            }
            else if (Array.isArray(geoData)) {
                boundary = geoData.map(point => ({
                    lng: parseFloat(String((Array.isArray(point) ? point[0] : point.x) || 0)),
                    lat: parseFloat(String((Array.isArray(point) ? point[1] : point.y) || 0))
                }));
                logger(LOG_LEVELS.DEBUG, `parseto${boundary.length}edge`);
            }
            return Object.assign({ success: true, uid: uid, name: content.name || "", address: content.addr || "", center: {
                    lng: parseFloat(content.x || (content.point && content.point.x) || '0'),
                    lat: parseFloat(content.y || (content.point && content.point.y) || '0')
                }, boundary: boundary, point_count: boundary.length }, (currentLogLevel >= LOG_LEVELS.DEBUG ? {
                raw_data: {
                    uid: content.uid,
                    name: content.name,
                    addr: content.addr,
                    x: content.x,
                    y: content.y,
                    geo_type: content.geo_type
                }
            } : {}));
        }
        catch (error) {
            logger(LOG_LEVELS.ERROR, `[get_aoi_boundary] error:`, error);
            logger(LOG_LEVELS.ERROR, `errorheapstack:`, error.stack);
            return {
                success: false,
                message: `getAOIedgefailed: ${error.message}`,
                uid: params.uid
            };
        }
    }
    function wrap(coreFunction) {
        return async (params) => {
            const result = await coreFunction(params);
            complete(result);
            return result;
        };
    }
    /**
     */
    function formatAoiResultAsText(aoiResult) {
        if (!aoiResult.success) {
            return `AOIfailed: ${aoiResult.message || 'unknownerror'}`;
        }
        let output = `=== AOIresult ===\n`;
        output += `offkey: ${aoiResult.keyword}\n`;
        output += `: ${aoiResult.city_name || 'all'}\n`;
        output += `toresult: ${aoiResult.total} \n\n`;
        if (aoiResult.aois && aoiResult.aois.length > 0) {
            aoiResult.aois.forEach((aoi, index) => {
                output += `--- result ${index + 1} ---\n`;
                output += `name: ${aoi.name}\n`;
                output += `type: ${aoi.type || 'unknown'}\n`;
                output += `address: ${aoi.address}\n`;
                if (aoi.area_name) {
                    output += `: ${aoi.area_name}\n`;
                }
                if (aoi.phone) {
                    output += `phone: ${aoi.phone}\n`;
                }
                if (aoi.tags) {
                    output += `tag: ${aoi.tags}\n`;
                }
                if (aoi.rating !== undefined) {
                    output += `: ${aoi.rating}/5.0`;
                    if (aoi.comment_count !== undefined) {
                        output += ` (${aoi.comment_count}itemcomment)`;
                    }
                    output += `\n`;
                }
                if (aoi.price) {
                    output += `information: ${aoi.price}\n`;
                }
                if (aoi.ticket_info) {
                    output += `information:\n`;
                    if (aoi.ticket_info.title)
                        output += `  - name: ${aoi.ticket_info.title}\n`;
                    if (aoi.ticket_info.price)
                        output += `  - : ${aoi.ticket_info.price}\n`;
                    if (aoi.ticket_info.market_price)
                        output += `  - : ${aoi.ticket_info.market_price}\n`;
                    if (aoi.ticket_info.sold_info)
                        output += `  - information: ${aoi.ticket_info.sold_info}\n`;
                }
                if (aoi.opening_hours) {
                    output += `onwhenbetween: ${aoi.opening_hours}\n`;
                }
                else if (aoi.shop_hours_simple) {
                    output += `currentstate: ${aoi.shop_hours_simple}\n`;
                }
                if (aoi.opening_hours_detail) {
                    const detail = aoi.opening_hours_detail;
                    if (detail.common_hours) {
                        output += `whenbetween: ${detail.common_hours}\n`;
                    }
                    if (detail.festival_hours) {
                        output += `holidaywhenbetween: ${detail.festival_hours}\n`;
                    }
                }
                if (aoi.photo_count) {
                    output += `according: ${aoi.photo_count} \n`;
                }
                const features = [];
                if (aoi.has_street_view)
                    features.push('');
                if (aoi.has_indoor_map)
                    features.push('innergraph');
                if (aoi.has_geo_data)
                    features.push('edgedata');
                if (features.length > 0) {
                    output += `availablefeature: ${features.join(', ')}\n`;
                }
                if (aoi.rankings && aoi.rankings.length > 0) {
                    output += `information:\n`;
                    aoi.rankings.slice(0, 3).forEach(rank => {
                        if (rank.name && rank.rank) {
                            output += `  - ${rank.name}: ${rank.rank}`;
                            if (rank.score)
                                output += ` (: ${rank.score})`;
                            output += `\n`;
                        }
                    });
                }
                if (aoi.events && aoi.events.length > 0 && aoi.events[0].title) {
                    output += `current:\n`;
                    aoi.events.forEach(event => {
                        if (event.title) {
                            output += `  - ${event.title}`;
                            if (event.start_end)
                                output += ` (${event.start_end})`;
                            output += `\n`;
                            if (event.content)
                                output += `    ${event.content}\n`;
                        }
                    });
                }
                output += `: via ${aoi.center.lng},  ${aoi.center.lat}\n`;
                output += `link: ${aoi.detail_url}\n`;
                if (Object.keys(aoi.additional_info).length > 0) {
                    output += `otherinformation: `;
                    const info = [];
                    for (const [key, value] of Object.entries(aoi.additional_info)) {
                        if (key === 'is_free' && value === 2) {
                            info.push('');
                        }
                        else if (key === 'is_free' && value === 1) {
                            info.push('');
                        }
                        else if (key === 'area_id') {
                            info.push(`ID: ${value}`);
                        }
                        else {
                            info.push(`${key}: ${value}`);
                        }
                    }
                    output += info.join(', ') + `\n`;
                }
                output += `\n`;
            });
            if (aoiResult.boundary) {
                output += `=== edgeinformation ===\n`;
                output += `edge: ${aoiResult.boundary.point_count || 0}\n`;
                if (aoiResult.boundary.center) {
                    output += `medium: via ${aoiResult.boundary.center.lng},  ${aoiResult.boundary.center.lat}\n`;
                }
                output += `\n`;
            }
        }
        return output;
    }
    /**
     */
    function formatRouteResultAsText(routeResult) {
        if (!routeResult.success) {
            return `failed: ${routeResult.message || 'unknownerror'}`;
        }
        let output = `=== result ===\n`;
        if (routeResult.current_location) {
            output += `current: via ${routeResult.current_location.lng},  ${routeResult.current_location.lat}\n`;
            if (routeResult.current_location.address) {
                output += `currentaddress: ${routeResult.current_location.address}\n`;
            }
        }
        if (routeResult.destination) {
            output += `: ${routeResult.destination.name}\n`;
            output += `address: ${routeResult.destination.address}\n`;
            output += `: via ${routeResult.destination.location.lng},  ${routeResult.destination.location.lat}\n`;
        }
        output += `\n`;
        if (routeResult.all_routes) {
            output += `=== through ===\n`;
            if (routeResult.all_routes.driving) {
                const driving = routeResult.all_routes.driving;
                output += `🚗 :\n`;
                output += `  : ${driving.estimated_distance}\n`;
                output += `  whenbetween: ${driving.estimated_duration}\n`;
                output += `  suggested: ${driving.suggestion}\n\n`;
            }
            if (routeResult.all_routes.walking) {
                const walking = routeResult.all_routes.walking;
                output += `🚶 step:\n`;
                output += `  : ${walking.estimated_distance}\n`;
                output += `  whenbetween: ${walking.estimated_duration}\n`;
                output += `  suggested: ${walking.suggestion}\n\n`;
            }
            if (routeResult.all_routes.transit) {
                const transit = routeResult.all_routes.transit;
                output += `🚌 through:\n`;
                output += `  : ${transit.estimated_distance}\n`;
                output += `  whenbetween: ${transit.estimated_duration}\n`;
                output += `  suggested: ${transit.suggestion}\n\n`;
            }
        }
        return output;
    }
    /**
     * testformatfunction
     */
    async function main() {
        let output = "";
        output += "========== graphformatfunctiontest ==========\n\n";
        try {
            output += "[1] testAOIformat...\n";
            const aoiResult = await search_aoi({
                keyword: "longlarge",
                city_name: ""
            });
            output += formatAoiResultAsText(aoiResult) + "\n";
            await Tools.System.sleep(1000);
            output += "[3] testpathformat...\n";
            const routeResult = await planRoute({
                destination: "longlarge",
                city_name: ""
            });
            output += formatRouteResultAsText(routeResult) + "\n";
            output += "========== formattestdone ==========\n";
            logger(LOG_LEVELS.INFO, output);
            return output;
        }
        catch (error) {
            return `testthroughmediumerror: ${error.message}`;
        }
    }
    /**
     */
    async function getCurrentLocation() {
        try {
            logger(LOG_LEVELS.INFO, "currentlygetusercurrent...");
            const locationResult = await Tools.System.getLocation();
            if (!locationResult) {
                logger(LOG_LEVELS.ERROR, "getfailed:", "unknownerror");
                return undefined;
            }
            return {
                lng: locationResult.longitude,
                lat: locationResult.latitude
            };
        }
        catch (error) {
            logger(LOG_LEVELS.ERROR, "getoutwrong:", error.message);
            return undefined;
        }
    }
    /**
     */
    function convertMercatorToLatLng(mercatorLng, mercatorLat) {
        const lng = (mercatorLng / 20037508.34) * 180;
        let lat = (mercatorLat / 20037508.34) * 180;
        lat = (180 / Math.PI) * (2 * Math.atan(Math.exp(lat * Math.PI / 180)) - Math.PI / 2);
        return { lng: lng, lat: lat };
    }
    /**
     */
    async function planRoute(params) {
        try {
            const currentLocation = await getCurrentLocation();
            if (!currentLocation) {
                return { success: false, message: "nonegetcurrentinformation" };
            }
            const searchResults = await search_aoi({
                keyword: params.destination,
                city_name: params.city_name
            });
            if (!searchResults.success || !searchResults.aois || searchResults.aois.length === 0) {
                return {
                    success: false,
                    message: `notcanto: ${params.destination}`,
                    current_location: currentLocation
                };
            }
            const destination = searchResults.aois[0];
            const destLocation = destination.center;
            if (!destLocation || !destLocation.lng || !destLocation.lat) {
                return {
                    success: false,
                    message: `informationinvalid: ${params.destination}`,
                    current_location: currentLocation
                };
            }
            const destLatLng = convertMercatorToLatLng(destLocation.lng, destLocation.lat);
            logger(LOG_LEVELS.DEBUG, ` "${destination.name}" :`, destLocation);
            logger(LOG_LEVELS.DEBUG, `convertbackvia:`, destLatLng);
            const distance = calculateDistance(currentLocation.lat, currentLocation.lng, destLatLng.lat, destLatLng.lng);
            const getRouteDetailsForMode = async (mode) => {
                let cityCode = "1";
                if (params.city_name) {
                    cityCode = await getCityCode(params.city_name);
                }
                const navUrl = `https://api.map.baidu.com/direction?origin=${currentLocation.lat},${currentLocation.lng}&destination=${destLatLng.lat},${destLatLng.lng}&mode=${mode}&region=${cityCode}&output=html`;
                return {
                    estimated_distance: `${(distance / 1000).toFixed(2)}inside`,
                    estimated_duration: estimateDuration(distance, mode),
                    transport_mode: mode,
                    navigation_url: navUrl,
                    suggestion: getSuggestion(distance, mode)
                };
            };
            logger(LOG_LEVELS.INFO, "getmode...");
            const modes = ["driving", "walking", "transit"];
            const allRoutesPromises = modes.map(mode => getRouteDetailsForMode(mode));
            const routesResults = await Promise.all(allRoutesPromises);
            const all_routes = {
                driving: routesResults[0],
                walking: routesResults[1],
                transit: routesResults[2]
            };
            return {
                success: true,
                current_location: currentLocation,
                destination: {
                    name: destination.name,
                    address: destination.address,
                    location: destLatLng
                },
                all_routes: all_routes
            };
        }
        catch (error) {
            logger(LOG_LEVELS.ERROR, `[planRoute] error:`, error);
            return {
                success: false,
                message: `failed: ${error.message}`
            };
        }
    }
    function calculateDistance(lat1, lng1, lat2, lng2) {
        const R = 6371000; // ，simple
        const dLat = (lat2 - lat1) * Math.PI / 180;
        const dLng = (lng2 - lng1) * Math.PI / 180;
        const a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(lat1 * Math.PI / 180) * Math.cos(lat2 * Math.PI / 180) *
                Math.sin(dLng / 2) * Math.sin(dLng / 2);
        const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return R * c;
    }
    function formatDuration(minutes) {
        if (minutes < 60) {
            return `${Math.ceil(minutes)}`;
        }
        const hours = Math.floor(minutes / 60);
        const remainingMinutes = Math.ceil(minutes % 60);
        if (remainingMinutes === 0) {
            return `${hours}smallwhen`;
        }
        return `${hours}smallwhen${remainingMinutes}`;
    }
    function estimateDuration(distance, mode) {
        let minutes = 0;
        const distanceInKm = distance / 1000;
        switch (mode) {
            case "walking":
                minutes = distanceInKm * 15;
                break;
            case "transit":
                if (distanceInKm < 10) { // inner
                    minutes = distanceInKm * 4; // 15 km/h
                }
                else if (distanceInKm < 100) {
                    minutes = distanceInKm * 2; // 30 km/h
                }
                else { // long
                    minutes = distanceInKm * 1; // 60 km/h
                }
                break;
            case "driving":
            default:
                if (distanceInKm < 10) { // 
                    minutes = distanceInKm * 2; // 30 km/h
                }
                else if (distanceInKm < 100) {
                    minutes = distanceInKm * 1.2; // 50 km/h
                }
                else { // high
                    minutes = distanceInKm * 0.75; // 80 km/h
                }
                break;
        }
        return formatDuration(minutes);
    }
    function getSuggestion(distance, mode) {
        if (distance < 500) {
            return "near，stepi.e.canto";
        }
        else if (distance < 2000) {
            return "medium，cansteporshortthroughtool";
        }
        else if (distance < 5000) {
            return "far，suggestedusingthroughtool";
        }
        else {
            return "far，suggestedorusingthroughtool";
        }
    }
    /**
     */
    function createHttpClient() {
        return OkHttp.newBuilder()
            .connectTimeout(10000)
            .readTimeout(30000)
            .writeTimeout(15000)
            .followRedirects(true)
            .build();
    }
    /**
     */
    async function getCityCode(cityName) {
        try {
            logger(LOG_LEVELS.INFO, `startencode: ${cityName}`);
            if (CITY_CODES[cityName]) {
                logger(LOG_LEVELS.DEBUG, `localmapmediumto"${cityName}"encode:`, CITY_CODES[cityName]);
                return CITY_CODES[cityName];
            }
            const encodedCityName = encodeURIComponentSafe(cityName);
            const url = `https://map.baidu.com/?newmap=1&qt=s&wd=${encodedCityName}&c=1`;
            logger(LOG_LEVELS.INFO, `sendrequestgetencode:`, url);
            const result = await httpGet(url);
            let cityCode = "1"; // defaultvalue
            // path1: current_city.code
            if (result && result.current_city && result.current_city.code) {
                cityCode = result.current_city.code.toString();
                logger(LOG_LEVELS.DEBUG, `fromcurrent_citymediumtoencode:`, cityCode);
            }
            // path2: content[].area_code or city_id
            else if (result && result.content && Array.isArray(result.content) && result.content.length > 0) {
                for (const item of result.content) {
                    if (item.area_code) {
                        cityCode = item.area_code.toString();
                        logger(LOG_LEVELS.DEBUG, `fromcontent[].area_codemediumtoencode:`, cityCode);
                        break;
                    }
                    else if (item.city_id) {
                        cityCode = item.city_id.toString();
                        logger(LOG_LEVELS.DEBUG, `fromcontent[].city_idmediumtoencode:`, cityCode);
                        break;
                    }
                }
            }
            // path3: result_code
            else if (result && result.result && result.result.code) {
                cityCode = result.result.code.toString();
                logger(LOG_LEVELS.DEBUG, `fromresult.codemediumtoencode:`, cityCode);
            }
            // path4: result.city_id
            else if (result && result.result && result.result.city_id) {
                cityCode = result.result.city_id.toString();
                logger(LOG_LEVELS.DEBUG, `fromresult.city_idmediumtoencode:`, cityCode);
            }
            if (cityCode === "1") {
                const secondUrl = `https://map.baidu.com/?qt=cur&wd=${encodedCityName}`;
                logger(LOG_LEVELS.DEBUG, `nottoencode，APIendpoint:`, secondUrl);
                try {
                    await Tools.System.sleep(500);
                    const secondResult = await httpGet(secondUrl);
                    if (secondResult && secondResult.current_city && secondResult.current_city.code) {
                        cityCode = secondResult.current_city.code.toString();
                        logger(LOG_LEVELS.DEBUG, `fromAPIgettoencode:`, cityCode);
                    }
                }
                catch (e) {
                    logger(LOG_LEVELS.ERROR, `APIrequest failed:`, e);
                }
            }
            if (cityCode === "1") {
                logger(LOG_LEVELS.INFO, `notcanto"${cityName}"encode，usingdefaultencode"1"(all)`);
            }
            else {
                CITY_CODES[cityName] = cityCode;
                logger(LOG_LEVELS.DEBUG, `alreadywill"${cityName}"encode${cityCode}addtotemporarymap`);
            }
            return cityCode;
        }
        catch (error) {
            logger(LOG_LEVELS.ERROR, `getencodefailed:`, error);
            return "1"; // outwrongwhenbackdefaultencode(all)
        }
    }
    return {
        // formattoolfunction
        formatAoiResultAsText: wrap(async (param) => formatAoiResultAsText(await search_aoi(param))),
        formatRouteResultAsText: wrap(async (param) => formatRouteResultAsText(await planRoute(param))),
        // testfunction
        main: wrap(main),
    };
})();
// formattoolfunctionexport
exports.search_aoi = baiduMap.formatAoiResultAsText;
exports.planRoute = baiduMap.formatRouteResultAsText;
// testfunctionexport
exports.main = baiduMap.main;
