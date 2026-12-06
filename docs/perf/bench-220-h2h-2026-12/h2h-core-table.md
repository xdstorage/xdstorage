| benchmark | params | v2.1.5 | 2.2.0 | delta |
|---|---|---|---|---|
| commitBatch | batchSize=10 | 1,367 | 1,309 | ×0.96 (-4.3%) |
| commitBatch | batchSize=100 | 138.4 | 142.3 | ×1.03 (+2.9%) |
| commitBatch | batchSize=1000 | 13.82 | 10.69 | ×0.77 (-22.7%) |
| commitBatch | batchSize=500 | 28.38 | 28.30 | ×1.00 (-0.3%) |
| loadById_indexBaseline |  | 213,431 | 203,687 | ×0.95 (-4.6%) |
| readOnlyTx |  | 74,432 | 76,750 | ×1.03 (+3.1%) |
| saveAndDeleteIndexedShipWithCrew |  | 464.0 | 533.3 | ×1.15 (+15.0%) |
| searchByOrTwoPrimaries |  | 173,756 | 166,248 | ×0.96 (-4.3%) |
| searchByPrimaryBetweenPagedLimit50 |  | 14,754 | 29,681 | ×2.01 (+101.2%) |
| searchByPrimaryBetweenSelective |  | 23,146 | 69,250 | ×2.99 (+199.2%) |
| searchByPrimaryBetweenWide |  | 11,774 | 16,568 | ×1.41 (+40.7%) |
| searchByPrimaryEquals |  | 206,678 | 229,706 | ×1.11 (+11.1%) |
| searchByPrimaryEqualsWithChildCriterion |  | 214,791 | 213,598 | ×0.99 (-0.6%) |
| searchByPrimaryEqualsWithFieldCriterion |  | 205,184 | 209,174 | ×1.02 (+1.9%) |
| searchByPrimaryGT |  | 14,271 | 26,793 | ×1.88 (+87.7%) |
| searchByPrimaryIn |  | 22,483 | 57,591 | ×2.56 (+156.2%) |
| searchByScanNotEqualsPrimary |  | 1,513 | 1,312 | ×0.87 (-13.3%) |
| searchByScanNullPrimaryFieldCriterion |  | 15,032 | 14,240 | ×0.95 (-5.3%) |
| updateShipRenameSearchKey |  | 1,141 | 1,434 | ×1.26 (+25.6%) |
| writeDataHeavy | journalWrites=false | 3,086 | 3,271 | ×1.06 (+6.0%) |
| writeDataHeavy | journalWrites=true | 8,105 | 10,039 | ×1.24 (+23.9%) |
| writeDurable | durableWrites=false | 8,271 | 10,094 | ×1.22 (+22.0%) |
| writeDurable | durableWrites=true | 86.81 | 59.12 | ×0.68 (-31.9%) |
